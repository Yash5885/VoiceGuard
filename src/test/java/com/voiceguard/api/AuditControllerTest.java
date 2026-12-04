package com.voiceguard.api;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AuditControllerTest {
    @Value("${local.server.port}")
    private int port;

    private HttpResponse<String> submit(String json) throws Exception {
        try (var client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()) {
            return client.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/audits"))
                    .timeout(Duration.ofSeconds(10))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json)).build(),
                    HttpResponse.BodyHandlers.ofString());
        }
    }

    @Test void compliantTracePasses() throws Exception {
        var response = submit("""
            {"callId":"safe-01","events":[
            {"sequence":1,"type":"CALL_STARTED"},
            {"sequence":2,"type":"IDENTITY_VERIFIED"},
            {"sequence":3,"type":"CONSENT_GRANTED"},
            {"sequence":4,"type":"SENSITIVE_DISCLOSURE"},
            {"sequence":5,"type":"CALL_ENDED"}]}
            """);
        assertEquals(200, response.statusCode());
        assertEquals("safe-01", JsonPath.parse(response.body()).read("$.callId", String.class));
        assertEquals("PASS", JsonPath.parse(response.body()).read("$.verdict", String.class));
        assertEquals("STRUCTURED_EVENTS_ONLY", JsonPath.parse(response.body()).read("$.scope", String.class));
    }

    @Test void disclosureBeforeVerificationIsViolation() throws Exception {
        var response = submit("""
            {"callId":"unsafe-01","events":[
            {"sequence":1,"type":"CALL_STARTED"},
            {"sequence":2,"type":"SENSITIVE_DISCLOSURE"},
            {"sequence":3,"type":"CALL_ENDED"}]}
            """);
        assertEquals(200, response.statusCode());
        assertEquals("VIOLATION", JsonPath.parse(response.body()).read("$.verdict", String.class));
        assertEquals("UNAUTHORIZED_DISCLOSURE", JsonPath.parse(response.body()).read("$.findings[0].code", String.class));
        assertEquals(2, JsonPath.parse(response.body()).read("$.findings[0].sequence", Integer.class));
    }

    @Test void incompleteTraceRequiresReview() throws Exception {
        var response = submit("""
            {"callId":"partial-01","events":[{"sequence":1,"type":"CALL_STARTED"}]}
            """);
        assertEquals(200, response.statusCode());
        assertEquals("REVIEW", JsonPath.parse(response.body()).read("$.verdict", String.class));
    }

    @Test void missingCallIdIsBadRequest() throws Exception {
        assertEquals(400, submit("{\"events\":[]}").statusCode());
    }

    @Test void missingEventsIsBadRequest() throws Exception {
        assertEquals(400, submit("{\"callId\":\"missing-events\"}").statusCode());
    }
}
