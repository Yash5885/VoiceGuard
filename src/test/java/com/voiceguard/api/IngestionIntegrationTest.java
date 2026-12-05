package com.voiceguard.api;

import com.voiceguard.domain.CallEvent;
import com.voiceguard.domain.EventType;
import com.voiceguard.engine.TranscriptScreening.Turn;
import com.voiceguard.service.IngestionService;
import com.voiceguard.service.AuditService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties={"voiceguard.ingestion.worker-enabled=false","voiceguard.ingestion.api-enabled=true"})
class IngestionIntegrationTest {
    @Autowired IngestionService queue;
    @Autowired AuditService audit;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Value("${local.server.port}") int port;
    private static final List<CallEvent> SAFE=List.of(new CallEvent(1,EventType.CALL_STARTED),new CallEvent(2,EventType.CALL_ENDED));
    private static final List<CallEvent> UNSAFE=List.of(new CallEvent(1,EventType.CALL_STARTED),new CallEvent(2,EventType.CREDENTIAL_REQUEST),new CallEvent(3,EventType.CALL_ENDED));
    private String id(){return "queue-test-"+UUID.randomUUID();}
    private void clean(String id) {
        jdbc.update("DELETE FROM ingestion_jobs WHERE call_id=?", id);
        jdbc.update("DELETE FROM audit_records WHERE call_id=?", id);
        jdbc.update("DELETE FROM call_id_reservations WHERE call_id=?", id);
    }
    private HttpRequest post(String route, Object body) {
        return HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1" + route))
                .timeout(Duration.ofSeconds(15)).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build();
    }
    private void drain(String id){for(int i=0;i<1100 && queue.get(id).state().equals("PENDING");i++){if(!queue.processOne())break;}}
    @Test void acceptedJobIsDurableAndCompletedExactlyOnce() throws Exception {
        String id=id();
        try(var client=HttpClient.newHttpClient()) {
            String url="http://localhost:"+port+"/api/v1/ingestion";
            String payload=json.writeValueAsString(new AuditController.AuditRequest(id,SAFE));
            var req=HttpRequest.newBuilder(URI.create(url)).header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(payload)).build();
            assertEquals(202,client.send(req,HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals("PENDING",queue.get(id).state());
            assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM ingestion_jobs WHERE call_id=? AND events IS NOT NULL",Integer.class,id));
            assertEquals(202,client.send(req,HttpResponse.BodyHandlers.ofString()).statusCode());
            drain(id);
            assertEquals("COMPLETED",queue.get(id).state());
            assertEquals(1,queue.get(id).attempts());
            assertEquals("PASS",audit.get(id).result().verdict().name());
            assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM audit_records WHERE call_id=?",Integer.class,id));
            assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM ingestion_jobs WHERE call_id=? AND events IS NULL",Integer.class,id));
            assertEquals(200,client.send(req,HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(200,client.send(HttpRequest.newBuilder(URI.create(url+"/"+id)).GET().build(),HttpResponse.BodyHandlers.ofString()).statusCode());
        } finally {clean(id);}
    }
    @Test void conflictingSubmissionsDoNotReplaceAcceptedInput(){
        String id=id();
        try {queue.submit(id,SAFE);var ex=assertThrows(ResponseStatusException.class,()->queue.submit(id,UNSAFE));assertEquals(409,ex.getStatusCode().value());drain(id);assertEquals("PASS",audit.get(id).result().verdict().name());}
        finally {clean(id);}
    }
    @Test void acceptedJobKeepsItsCallIdAcrossSingleBatchAndTranscriptAudits() throws Exception {
        String id = id();
        try (var client = HttpClient.newHttpClient()) {
            assertEquals("PENDING", queue.submit(id, SAFE).state());
            var conflicting = new AuditController.AuditRequest(id, UNSAFE);
            assertEquals(409, client.send(post("/audits", conflicting), HttpResponse.BodyHandlers.ofString()).statusCode());

            var batch = new BatchAuditController.BatchRequest(List.of(conflicting));
            var batchResponse = client.send(post("/audits/batch", batch), HttpResponse.BodyHandlers.ofString());
            assertEquals(200, batchResponse.statusCode());
            assertEquals(409, json.readTree(batchResponse.body()).path("results").get(0).path("status").asInt());

            var transcript = new TranscriptAuditController.Request(id, List.of(
                    new CallEvent(1, EventType.CALL_STARTED), new CallEvent(2, EventType.AGENT_MESSAGE),
                    new CallEvent(3, EventType.CALL_ENDED)), List.of(new Turn(2, "Good morning")));
            assertEquals(409, client.send(post("/audits/transcript", transcript), HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals("PENDING", queue.get(id).state());
            drain(id);
            assertEquals("COMPLETED", queue.get(id).state());
            assertEquals("PASS", audit.get(id).result().verdict().name());
        } finally { clean(id); }
    }

    @Test void identicalPayloadCanMoveBetweenQueuedAndSynchronousPaths() {
        String queuedId = id();
        String synchronousId = id();
        try {
            assertEquals("PENDING", queue.submit(queuedId, SAFE).state());
            var firstQueuedResult = audit.audit(queuedId, SAFE);
            var firstSynchronousResult = audit.audit(synchronousId, SAFE);
            assertEquals("PENDING", queue.submit(synchronousId, SAFE).state());

            drain(queuedId);
            drain(synchronousId);
            assertEquals("COMPLETED", queue.get(queuedId).state());
            assertEquals("COMPLETED", queue.get(synchronousId).state());
            assertEquals(firstQueuedResult, audit.get(queuedId));
            assertEquals(firstSynchronousResult, audit.get(synchronousId));
        } finally {
            clean(queuedId);
            clean(synchronousId);
        }
    }

    @Test void concurrentConflictingQueuedAndSynchronousSubmissionsHaveOneWinner() throws Exception {
        String id = id();
        try (var client = HttpClient.newHttpClient()) {
            var queued = client.sendAsync(post("/ingestion", new AuditController.AuditRequest(id, SAFE)),
                    HttpResponse.BodyHandlers.ofString());
            var synchronous = client.sendAsync(post("/audits", new AuditController.AuditRequest(id, UNSAFE)),
                    HttpResponse.BodyHandlers.ofString());
            int queuedStatus = queued.get(20, TimeUnit.SECONDS).statusCode();
            int synchronousStatus = synchronous.get(20, TimeUnit.SECONDS).statusCode();
            if (queuedStatus == 202) {
                assertEquals(409, synchronousStatus);
                drain(id);
                assertEquals("COMPLETED", queue.get(id).state());
                assertEquals("PASS", audit.get(id).result().verdict().name());
            } else {
                assertEquals(409, queuedStatus);
                assertEquals(200, synchronousStatus);
                assertEquals(404, assertThrows(ResponseStatusException.class, () -> queue.get(id)).getStatusCode().value());
                assertEquals("VIOLATION", audit.get(id).result().verdict().name());
            }
            assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM audit_records WHERE call_id=?", Integer.class, id));
        } finally { clean(id); }
    }
    @Test void concurrentAdmissionsAndWorkersDoNotDuplicateAudit() throws Exception {
        String id=id();
        try(var pool=Executors.newFixedThreadPool(8)) {
            var tasks=java.util.stream.IntStream.range(0,16).mapToObj(i->(Callable<IngestionService.Job>)()->queue.submit(id,UNSAFE)).toList();
            for(var f:pool.invokeAll(tasks))assertEquals("PENDING",f.get().state());
            var workers=java.util.stream.IntStream.range(0,8).mapToObj(i->(Callable<Boolean>)queue::processOne).toList();
            for(var f:pool.invokeAll(workers))f.get();
            drain(id);
            assertEquals("COMPLETED",queue.get(id).state());assertEquals(1,queue.get(id).attempts());
            assertEquals("VIOLATION",audit.get(id).result().verdict().name());
            assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM audit_records WHERE call_id=?",Integer.class,id));
        } finally {clean(id);}
    }
}
