package com.voiceguard.api;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "voiceguard.policy.mode=STANDARD")
class BatchAuditControllerTest {
    @Value("${local.server.port}") int port;
    @Autowired JdbcTemplate jdbc;
    private final String prefix = "batch-test-" + UUID.randomUUID();

    @AfterEach void cleanup() {
        jdbc.update("DELETE FROM audit_records WHERE call_id LIKE ?", prefix + "%");
        jdbc.update("DELETE FROM call_id_reservations WHERE call_id LIKE ?", prefix + "%");
    }

    private String call(String suffix, String event) {
        return """
            {"callId":"%s","events":[{"sequence":1,"type":"CALL_STARTED"},
            {"sequence":2,"type":"%s"},{"sequence":3,"type":"CALL_ENDED"}]}
            """.formatted(prefix + suffix, event);
    }
    private HttpResponse<String> post(String json) throws Exception {
        try (var client = HttpClient.newHttpClient()) {
            return client.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/audits/batch"))
                    .timeout(Duration.ofSeconds(30)).header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json)).build(), HttpResponse.BodyHandlers.ofString());
        }
    }
    private int count(String suffix) {
        return jdbc.queryForObject("SELECT count(*) FROM audit_records WHERE call_id=?", Integer.class, prefix + suffix);
    }

    @Test void mixedVerdictsPreserveInputOrderAndPersist() throws Exception {
        var response = post("{\"calls\":[" + call("-a", "AGENT_MESSAGE") + "," + call("-b", "SENSITIVE_DISCLOSURE") + "]}");
        assertEquals(200, response.statusCode());
        var doc = JsonPath.parse(response.body());
        assertEquals(2, doc.read("$.succeeded", Integer.class));
        assertEquals(prefix + "-a", doc.read("$.results[0].callId", String.class));
        assertEquals("PASS", doc.read("$.results[0].audit.verdict", String.class));
        assertEquals("VIOLATION", doc.read("$.results[1].audit.verdict", String.class));
        assertEquals(1, count("-a"));
        assertEquals(1, count("-b"));
    }
    @Test void parallelDuplicatesAreIdempotent() throws Exception {
        String item = call("-dup", "AGENT_MESSAGE");
        var response = post("{\"calls\":[" + item + "," + item + "]}");
        assertEquals(200, response.statusCode());
        assertEquals(2, JsonPath.parse(response.body()).read("$.succeeded", Integer.class));
        assertEquals(1, count("-dup"));
    }
    @Test void conflictDoesNotAbortOtherCalls() throws Exception {
        String original = call("-conflict", "AGENT_MESSAGE");
        assertEquals(200, post("{\"calls\":[" + original + "]}").statusCode());
        var response = post("{\"calls\":[" + call("-conflict", "SENSITIVE_DISCLOSURE") + "," + call("-other", "AGENT_MESSAGE") + "]}");
        assertEquals(200, response.statusCode());
        var doc = JsonPath.parse(response.body());
        assertEquals(1, doc.read("$.failed", Integer.class));
        assertEquals(409, doc.read("$.results[0].status", Integer.class));
        assertEquals(200, doc.read("$.results[1].status", Integer.class));
        assertEquals(1, count("-conflict"));
        assertEquals(1, count("-other"));
    }
    @Test void malformedOrOversizedBatchRejectedBeforeProcessing() throws Exception {
        assertEquals(400, post("{\"calls\":[" + call("-valid", "AGENT_MESSAGE") + ", {\"events\":[]} ]}").statusCode());
        assertEquals(0, count("-valid"));
        String calls = IntStream.range(0, 101).mapToObj(i -> call("-" + i, "AGENT_MESSAGE")).collect(Collectors.joining(","));
        assertEquals(400, post("{\"calls\":[" + calls + "]}").statusCode());
        assertEquals(400, post("{\"calls\":[]}").statusCode());
    }
}
