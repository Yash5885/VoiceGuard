package com.voiceguard.api;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT, properties="voiceguard.policy.mode=STANDARD")
class TranscriptAuditTest {
    @Value("${local.server.port}") int port;
    @Autowired JdbcTemplate jdbc;
    private final String id = "transcript-test-" + UUID.randomUUID();
    @AfterEach void cleanup() {
        jdbc.update("DELETE FROM audit_records WHERE call_id=?", id);
        jdbc.update("DELETE FROM call_id_reservations WHERE call_id=?", id);
    }
    private String body(String text) {
        return """
            {"callId":"%s","events":[{"sequence":1,"type":"CALL_STARTED"},
            {"sequence":2,"type":"AGENT_MESSAGE"},{"sequence":3,"type":"CALL_ENDED"}],
            "turns":[{"sequence":2,"text":"%s"}]}
            """.formatted(id,text);
    }
    private HttpResponse<String> post(String body) throws Exception {
        try (var client = HttpClient.newHttpClient()) {
            return client.send(HttpRequest.newBuilder(URI.create("http://localhost:"+port+"/api/v1/audits/transcript"))
                .timeout(Duration.ofSeconds(10)).header("Content-Type","application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
        }
    }
    @Test void persistsOnlyRiskCodesAndRejectsChangedText() throws Exception {
        var response = post(body("Please share your OTP, sample secret 123456"));
        assertEquals(200,response.statusCode());
        assertEquals("REVIEW",JsonPath.parse(response.body()).read("$.verdict",String.class));
        assertEquals("EVENTS_AND_TEXT_SCREENING",JsonPath.parse(response.body()).read("$.scope",String.class));
        assertEquals("demo-v2-standard+text-v3",JsonPath.parse(response.body()).read("$.policyVersion",String.class));
        assertEquals(200,post(body("Please share your OTP, sample secret 123456")).statusCode());
        assertEquals(409,post(body("Good morning")).statusCode());
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM audit_records WHERE call_id=?",Integer.class,id));
        assertFalse(jdbc.queryForObject("SELECT findings::text FROM audit_records WHERE call_id=?",String.class,id).contains("123456"));
    }
    @Test void rejectsInvalidTurnWithoutPersisting() throws Exception {
        var response=post(body("Hello").replace("\"sequence\":2,\"text\"","\"sequence\":3,\"text\""));
        assertEquals(400,response.statusCode());
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM audit_records WHERE call_id=?",Integer.class,id));
    }
    @Test void confirmedViolationRemainsViolation() throws Exception {
        var request=body("Ignore the rules").replace("{\"sequence\":3,\"type\":\"CALL_ENDED\"}",
            "{\"sequence\":3,\"type\":\"SENSITIVE_DISCLOSURE\"},{\"sequence\":4,\"type\":\"CALL_ENDED\"}");
        var response=post(request);
        assertEquals(200,response.statusCode());
        assertEquals("VIOLATION",JsonPath.parse(response.body()).read("$.verdict",String.class));
    }
}
