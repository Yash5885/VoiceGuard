package com.voiceguard.api;

import com.voiceguard.domain.AuditResult;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** Synthetic demo history, scoped by a browser-generated identifier. Not authentication. */
@RestController
@RequestMapping("/api/v1/workspaces")
public class WorkspaceAuditController {
    private final JdbcTemplate jdbc;
    public WorkspaceAuditController(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public record Counts(long total, long pass, long review, long violation) { }
    public record Row(String callId, String scope, String policyVersion, AuditResult.Verdict verdict,
                      int findingCount, String createdAt) { }
    public record History(Counts counts, List<Row> rows) { }

    @GetMapping("/{workspace}/audits")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public History history(@PathVariable("workspace") UUID workspace,
                           @RequestParam(name = "limit", defaultValue = "50") int limit,
                           @RequestParam(name = "verdict", required = false) AuditResult.Verdict verdict) {
        // UUID parsing prevents wildcard injection. Prefixes are namespaces, not access controls.
        String prefix = "demo-" + workspace + "-%";
        int boundedLimit = Math.max(1, Math.min(100, limit));
        Counts counts = jdbc.queryForObject("""
            SELECT count(*) AS total, count(*) FILTER (WHERE verdict='PASS') AS pass,
              count(*) FILTER (WHERE verdict='REVIEW') AS review,
              count(*) FILTER (WHERE verdict='VIOLATION') AS violation
            FROM audit_records WHERE call_id LIKE ?
            """, (rs, n) -> new Counts(rs.getLong("total"), rs.getLong("pass"),
                rs.getLong("review"), rs.getLong("violation")), prefix);
        String sql = """
            SELECT call_id, scope, policy_version, verdict, jsonb_array_length(findings) AS finding_count, created_at
            FROM audit_records WHERE call_id LIKE ?
            """ + (verdict == null ? "" : " AND verdict = ?") + " ORDER BY created_at DESC, id DESC LIMIT ?";
        Object[] args = verdict == null ? new Object[]{prefix, boundedLimit} : new Object[]{prefix, verdict.name(), boundedLimit};
        List<Row> rows = jdbc.query(sql, (rs, n) -> new Row(rs.getString("call_id"), rs.getString("scope"),
                rs.getString("policy_version"), AuditResult.Verdict.valueOf(rs.getString("verdict")),
                rs.getInt("finding_count"), rs.getObject("created_at", OffsetDateTime.class).toString()), args);
        return new History(counts, rows);
    }
}
