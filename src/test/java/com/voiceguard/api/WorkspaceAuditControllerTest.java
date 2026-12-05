package com.voiceguard.api;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import java.net.URI;
import java.net.http.*;
import java.util.UUID;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class WorkspaceAuditControllerTest {
    @Value("${local.server.port}") int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Test void historyIsPersistentScopedAndFilterable() throws Exception {
        UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        String one = "demo-"+a+"-one", two = "demo-"+a+"-two", other = "demo-"+b+"-other";
        String root = "http://localhost:"+port+"/api/v1";
        try (var client = HttpClient.newHttpClient()) {
            for (String id : new String[]{one,two,other}) {
                String type = id.equals(two) ? "CREDENTIAL_REQUEST" : "AGENT_MESSAGE";
                var body = """
                    {"callId":"%s","events":[{"sequence":1,"type":"CALL_STARTED"},{"sequence":2,"type":"%s"},{"sequence":3,"type":"CALL_ENDED"}]}
                    """.formatted(id,type);
                var post = HttpRequest.newBuilder(URI.create(root+"/audits")).header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(body)).build();
                assertEquals(200,client.send(post,HttpResponse.BodyHandlers.ofString()).statusCode());
                if(id.equals(one)) assertEquals(200,client.send(post,HttpResponse.BodyHandlers.ofString()).statusCode());
            }
            String endpoint=root+"/workspaces/"+a+"/audits";
            var all=client.send(HttpRequest.newBuilder(URI.create(endpoint)).GET().build(),HttpResponse.BodyHandlers.ofString());
            assertEquals(200,all.statusCode());
            var result=json.readTree(all.body());
            assertEquals(2,result.path("counts").path("total").asInt());
            assertEquals(1,result.path("counts").path("pass").asInt());
            assertEquals(1,result.path("counts").path("violation").asInt());
            assertEquals(2,result.path("rows").size());
            assertFalse(all.body().contains(other));
            var filtered=client.send(HttpRequest.newBuilder(URI.create(endpoint+"?verdict=VIOLATION&limit=1")).GET().build(),HttpResponse.BodyHandlers.ofString());
            assertEquals(200,filtered.statusCode());
            var selected=json.readTree(filtered.body());
            assertEquals(2,selected.path("counts").path("total").asInt());
            assertEquals(1,selected.path("rows").size());
            assertEquals(two,selected.path("rows").get(0).path("callId").asText());
        } finally {
            jdbc.update("DELETE FROM audit_records WHERE call_id IN (?,?,?)", one, two, other);
            jdbc.update("DELETE FROM call_id_reservations WHERE call_id IN (?,?,?)", one, two, other);
        }
    }
}
