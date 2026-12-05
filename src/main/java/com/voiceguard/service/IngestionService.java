package com.voiceguard.service;

import com.voiceguard.domain.CallEvent;
import com.voiceguard.persistence.AuditRepository;
import com.voiceguard.persistence.AuditRepository.Reservation;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

/** Durable structured-call inbox. The worker and audit insert share a database transaction. */
@Service
public class IngestionService {
    private static final int MAX_PENDING = 1000;
    private static final int MAX_ATTEMPTS = 5;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final AuditService auditService;
    private final AuditRepository repository;
    private final TransactionTemplate tx;

    public record Job(String callId, String state, int attempts, String errorCode) { }
    private record Pending(String callId, String events, int attempts) { }

    public IngestionService(JdbcTemplate jdbc, ObjectMapper json, AuditService auditService,
                            AuditRepository repository, PlatformTransactionManager manager) {
        this.jdbc = jdbc;
        this.json = json;
        this.auditService = auditService;
        this.repository = repository;
        this.tx = new TransactionTemplate(manager);
        this.tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    public Job submit(String callId, List<CallEvent> events) {
        String hash = AuditService.hashEvents(events);
        return tx.execute(status -> {
            // Serialize admissions across replicas so the pending cap cannot race.
            jdbc.execute("SELECT pg_advisory_xact_lock(58145103017)");
            // Preserve retries and status for any legacy job that lost its ID before reservations existed.
            var hashes = jdbc.query("SELECT request_hash FROM ingestion_jobs WHERE call_id = ?",
                    (rs, n) -> rs.getString(1), callId);
            if (!hashes.isEmpty()) {
                if (!hashes.getFirst().equals(hash)) throw AuditService.callIdConflict();
                return get(callId);
            }
            if (repository.reserveCallId(callId, hash) == Reservation.CONFLICT) {
                throw AuditService.callIdConflict();
            }
            Long pending = jdbc.queryForObject("SELECT count(*) FROM ingestion_jobs WHERE state='PENDING'", Long.class);
            if (pending != null && pending >= MAX_PENDING) {
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Ingestion queue full; retry later");
            }
            jdbc.update("INSERT INTO ingestion_jobs(call_id,request_hash,events) VALUES (?,?,CAST(? AS jsonb))",
                    callId, hash, json.writeValueAsString(events));
            return get(callId);
        });
    }

    public Job get(String callId) {
        return jdbc.query("SELECT call_id,state,attempts,error_code FROM ingestion_jobs WHERE call_id=?",
                (rs, n) -> new Job(rs.getString(1), rs.getString(2), rs.getInt(3), rs.getString(4)), callId)
                .stream().findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Job not found"));
    }

    /** Returns false if no eligible job. SKIP LOCKED permits independent workers without double processing. */
    public boolean processOne() {
        var picked = new AtomicReference<Pending>();
        try {
            return Boolean.TRUE.equals(tx.execute(status -> {
                Optional<Pending> next = jdbc.query("""
                    SELECT call_id,events::text,attempts FROM ingestion_jobs
                    WHERE state='PENDING' AND available_at <= CURRENT_TIMESTAMP
                    ORDER BY available_at,created_at,call_id LIMIT 1 FOR UPDATE SKIP LOCKED
                    """, (rs, n) -> new Pending(rs.getString(1),rs.getString(2),rs.getInt(3)))
                    .stream().findFirst();
                if (next.isEmpty()) return false;
                Pending job = next.get();
                picked.set(job);
                // Nested REQUIRED transaction joins this transaction; a crash rolls back both writes.
                auditService.audit(job.callId(), Arrays.asList(json.readValue(job.events(), CallEvent[].class)));
                jdbc.update("""
                    UPDATE ingestion_jobs SET state='COMPLETED', events=NULL, attempts=attempts+1,
                      error_code=NULL, updated_at=CURRENT_TIMESTAMP WHERE call_id=?
                    """,job.callId());
                return true;
            }));
        } catch (RuntimeException ex) {
            Pending job = picked.get();
            if (job == null) throw ex; // DB unavailable before claim: no durable work changed.
            boolean conflict = ex instanceof ResponseStatusException r && r.getStatusCode().value() == 409;
            boolean terminal = conflict || job.attempts()+1 >= MAX_ATTEMPTS;
            // The first transaction rolled back. Conditional update avoids overwriting a job
            // another worker completed or already retried in the meantime.
            jdbc.update("""
                UPDATE ingestion_jobs SET state=?, attempts=attempts+1,
                  events=CASE WHEN ? THEN NULL ELSE events END, error_code=?,
                  available_at=CURRENT_TIMESTAMP + (? * INTERVAL '1 second'), updated_at=CURRENT_TIMESTAMP
                WHERE call_id=? AND state='PENDING' AND attempts=?
                """,terminal ? "FAILED" : "PENDING", terminal,
                conflict ? "CALL_ID_CONFLICT" : terminal ? "RETRY_LIMIT" : "RETRY_PENDING",
                1 << Math.min(job.attempts(), 4), job.callId(),job.attempts());
            return true;
        }
    }
}
