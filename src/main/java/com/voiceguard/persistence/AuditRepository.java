package com.voiceguard.persistence;

import com.voiceguard.domain.AuditResult;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.ObjectMapper;

import java.util.Arrays;
import java.util.Optional;

/** Uses PostgreSQL's unique constraint to arbitrate concurrent submissions. */
@Repository
public class AuditRepository {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public AuditRepository(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    public record StoredAudit(String callId, String requestHash, String scope,
                              String policyVersion, AuditResult result) { }

    public int insertIfAbsent(StoredAudit audit) {
        return jdbc.update("""
                INSERT INTO audit_records
                    (call_id, request_hash, scope, verdict, policy_version, findings)
                VALUES (?, ?, ?, ?, ?, CAST(? AS jsonb))
                ON CONFLICT (call_id) DO NOTHING
                """, audit.callId(), audit.requestHash(), audit.scope(),
                audit.result().verdict().name(), audit.policyVersion(),
                json.writeValueAsString(audit.result().findings()));
    }

    public Optional<StoredAudit> findByCallId(String callId) {
        return jdbc.query("""
                SELECT call_id, request_hash, scope, verdict, policy_version, findings
                FROM audit_records WHERE call_id = ?
                """, (rs, row) -> new StoredAudit(rs.getString("call_id"),
                rs.getString("request_hash"), rs.getString("scope"),
                rs.getString("policy_version"), new AuditResult(
                AuditResult.Verdict.valueOf(rs.getString("verdict")),
                Arrays.asList(json.readValue(rs.getString("findings"), AuditResult.Finding[].class)))),
                callId).stream().findFirst();
    }
}
