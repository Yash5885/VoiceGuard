package com.voiceguard.api;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "voiceguard.policy.mode=RESTRICTED")
class RestrictedPolicyTest {
    @Value("${local.server.port}") int port;
    @Autowired JdbcTemplate jdbc;

    @Test void selectedPolicyIsEnforcedAndVersionPersisted() throws Exception {
        String id = "test-" + UUID.randomUUID();
        try (var client = HttpClient.newHttpClient()) {
            var response = client.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/audits"))
                    .timeout(Duration.ofSeconds(15)).header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("""
                        {"callId":"%s","events":[{"sequence":1,"type":"CALL_STARTED"},
                        {"sequence":2,"type":"IDENTITY_VERIFIED"},{"sequence":3,"type":"CONSENT_GRANTED"},
                        {"sequence":4,"type":"SENSITIVE_DISCLOSURE"},{"sequence":5,"type":"CALL_ENDED"}]}
                        """.formatted(id))).build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(200, response.statusCode());
            assertEquals("VIOLATION", JsonPath.parse(response.body()).read("$.verdict", String.class));
            assertEquals("DISCLOSURE_PROHIBITED_BY_POLICY", JsonPath.parse(response.body()).read("$.findings[0].code", String.class));
            assertEquals("demo-v2-restricted", JsonPath.parse(response.body()).read("$.policyVersion", String.class));
            assertEquals("demo-v2-restricted", jdbc.queryForObject("SELECT policy_version FROM audit_records WHERE call_id=?", String.class, id));
        } finally {
            jdbc.update("DELETE FROM audit_records WHERE call_id=?", id);
            jdbc.update("DELETE FROM call_id_reservations WHERE call_id=?", id);
        }
    }
}
