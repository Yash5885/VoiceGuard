package com.voiceguard.api;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AuditPersistenceTest {
    @Value("${local.server.port}") int port;
    @Autowired JdbcTemplate jdbc;

    private URI uri(String suffix) { return URI.create("http://localhost:" + port + "/api/v1/audits" + suffix); }
    private HttpRequest post(String id, String event) {
        return HttpRequest.newBuilder(uri("")).timeout(Duration.ofSeconds(15))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("""
                    {"callId":"%s","events":[{"sequence":1,"type":"CALL_STARTED"},
                    {"sequence":2,"type":"%s"},{"sequence":3,"type":"CALL_ENDED"}]}
                    """.formatted(id, event))).build();
    }
    private HttpResponse<String> send(HttpClient client, HttpRequest request) throws Exception {
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }
    private int count(String id) {
        return jdbc.queryForObject("SELECT count(*) FROM audit_records WHERE call_id=?", Integer.class, id);
    }
    private void cleanup(String id) {
        jdbc.update("DELETE FROM audit_records WHERE call_id=?", id);
        jdbc.update("DELETE FROM call_id_reservations WHERE call_id=?", id);
    }
    private String id() { return "test-" + UUID.randomUUID(); }

    @Test void savesAndRetrievesFindings() throws Exception {
        String id = id();
        try (var client = HttpClient.newHttpClient()) {
            var created = send(client, post(id, "SENSITIVE_DISCLOSURE"));
            assertEquals(200, created.statusCode());
            assertTrue(created.body().contains("UNAUTHORIZED_DISCLOSURE"));
            var read = send(client, HttpRequest.newBuilder(uri("/" + id)).GET().build());
            assertEquals(200, read.statusCode());
            assertEquals(created.body(), read.body());
            assertEquals(1, count(id));
        } finally { cleanup(id); }
    }

    @Test void identicalRetryReturnsOriginalAndDoesNotDuplicate() throws Exception {
        String id = id();
        try (var client = HttpClient.newHttpClient()) {
            var first = send(client, post(id, "AGENT_MESSAGE"));
            var second = send(client, post(id, "AGENT_MESSAGE"));
            assertEquals(200, first.statusCode());
            assertEquals(200, second.statusCode());
            assertEquals(first.body(), second.body());
            assertEquals(1, count(id));
        } finally { cleanup(id); }
    }

    @Test void conflictingRetryReturns409WithoutChangingRecord() throws Exception {
        String id = id();
        try (var client = HttpClient.newHttpClient()) {
            var first = send(client, post(id, "AGENT_MESSAGE"));
            assertEquals(200, first.statusCode());
            assertEquals(409, send(client, post(id, "SENSITIVE_DISCLOSURE")).statusCode());
            assertEquals(first.body(), send(client, HttpRequest.newBuilder(uri("/" + id)).GET().build()).body());
            assertEquals(1, count(id));
        } finally { cleanup(id); }
    }

    @Test void missingAuditReturns404() throws Exception {
        try (var client = HttpClient.newHttpClient()) {
            assertEquals(404, send(client, HttpRequest.newBuilder(uri("/" + id())).GET().build()).statusCode());
        }
    }

    @Test void concurrentIdenticalRetriesCreateOneRow() throws Exception {
        String id = id();
        try (var client = HttpClient.newHttpClient()) {
            var first = client.sendAsync(post(id, "AGENT_MESSAGE"), HttpResponse.BodyHandlers.ofString());
            var second = client.sendAsync(post(id, "AGENT_MESSAGE"), HttpResponse.BodyHandlers.ofString());
            CompletableFuture.allOf(first, second).join();
            assertEquals(200, first.join().statusCode());
            assertEquals(200, second.join().statusCode());
            assertEquals(first.join().body(), second.join().body());
            assertEquals(1, count(id));
        } finally { cleanup(id); }
    }

    @Test void concurrentConflictingSubmissionsHaveOneWinner() throws Exception {
        String id = id();
        try (var client = HttpClient.newHttpClient()) {
            var first = client.sendAsync(post(id, "AGENT_MESSAGE"), HttpResponse.BodyHandlers.ofString());
            var second = client.sendAsync(post(id, "SENSITIVE_DISCLOSURE"), HttpResponse.BodyHandlers.ofString());
            CompletableFuture.allOf(first, second).join();
            int a = first.join().statusCode(), b = second.join().statusCode();
            assertTrue((a == 200 && b == 409) || (a == 409 && b == 200));
            assertEquals(1, count(id));
        } finally { cleanup(id); }
    }
}
