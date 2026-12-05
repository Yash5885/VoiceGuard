package com.voiceguard.service;

import com.voiceguard.domain.CallEvent;
import com.voiceguard.engine.SafetyVerifier;
import com.voiceguard.engine.SafetyPolicy;
import com.voiceguard.engine.TranscriptScreening;
import com.voiceguard.engine.SemanticAdvisor.Advice;
import com.voiceguard.domain.AuditResult;
import java.util.ArrayList;
import com.voiceguard.engine.TranscriptScreening.Turn;
import java.nio.ByteBuffer;
import org.springframework.beans.factory.annotation.Value;
import com.voiceguard.persistence.AuditRepository;
import com.voiceguard.persistence.AuditRepository.StoredAudit;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

@Service
public class AuditService {
    public static final String SCOPE = "STRUCTURED_EVENTS_ONLY";
    private final SafetyVerifier verifier;
    private final SafetyPolicy policy;
    private final AuditRepository repository;

    public AuditService(AuditRepository repository,
                        @Value("${voiceguard.policy.mode:STANDARD}") String mode) {
        this.repository = repository;
        this.policy = SafetyPolicy.valueOf(mode);
        this.verifier = new SafetyVerifier(policy);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public StoredAudit audit(String callId, List<CallEvent> events) {
        String hash = hashEvents(events);
        var existing = existingAuditOrReserve(callId, hash);
        if (existing.isPresent()) return existing.get();
        var candidate = new StoredAudit(callId, hash, SCOPE, policy.version(), verifier.audit(events));
        if (repository.insertIfAbsent(candidate) == 1) return candidate;
        // A concurrent transaction won the insert. READ COMMITTED sees its committed row.
        return requireSameRequest(repository.findByCallId(callId).orElseThrow(), hash);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public StoredAudit auditTranscript(String callId, List<CallEvent> events, List<Turn> turns, Advice advice) {
        try { TranscriptScreening.validate(events, turns); }
        catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid or unaligned transcript");
        }
        String hash = hashTranscript(events, turns);
        var existing = existingAuditOrReserve(callId, hash);
        if (existing.isPresent()) return existing.get();
        var result = new TranscriptScreening().audit(verifier.audit(events), turns);
        var findings = new ArrayList<>(result.findings());
        findings.addAll(advice.findings());
        var combined = new AuditResult(result.verdict(), findings);
        var candidate = new StoredAudit(callId, hash,
                advice.enabled() ? "EVENTS_TEXT_MODEL_ADVISORY" : TranscriptScreening.SCOPE,
                policy.version() + "+text-v3" + advice.versionSuffix(), combined);
        if (repository.insertIfAbsent(candidate) == 1) return candidate;
        return requireSameRequest(repository.findByCallId(callId).orElseThrow(), hash);
    }

    private static String hashTranscript(List<CallEvent> events, List<Turn> turns) {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            digest.update(("voiceguard-transcript-v1\n" + hashEvents(events)).getBytes(StandardCharsets.UTF_8));
            for (Turn turn : turns) {
                // Length-prefix the original UTF-16 code units to prevent delimiter ambiguity,
                // including distinct malformed surrogate sequences.
                digest.update(ByteBuffer.allocate(12).putLong(turn.sequence()).putInt(turn.text().length()).array());
                for (int i = 0; i < turn.text().length(); i++) {
                    char ch = turn.text().charAt(i);
                    digest.update((byte) (ch >>> 8));
                    digest.update((byte) ch);
                }
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException ex) { throw new IllegalStateException(ex); }
    }

    public StoredAudit get(String callId) {
        return repository.findByCallId(callId).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Audit not found"));
    }

    private Optional<StoredAudit> existingAuditOrReserve(String callId, String hash) {
        return switch (repository.reserveCallId(callId, hash)) {
            case NEW -> Optional.empty();
            case EXISTING -> repository.findByCallId(callId).map(stored -> requireSameRequest(stored, hash));
            case CONFLICT -> throw callIdConflict();
        };
    }

    private StoredAudit requireSameRequest(StoredAudit stored, String hash) {
        if (!stored.requestHash().equals(hash)) throw callIdConflict();
        return stored;
    }

    static ResponseStatusException callIdConflict() {
        return new ResponseStatusException(HttpStatus.CONFLICT, "Call ID already used with different input");
    }

    // Canonical representation of the parsed event list, independent of JSON formatting.
    // Separators cannot occur in numeric sequences or enum names; nulls have distinct markers.
    static String hashEvents(List<CallEvent> events) {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            digest.update("voiceguard-events-v1\n".getBytes(StandardCharsets.UTF_8));
            for (CallEvent event : events) {
                String line = event == null ? "NULL_EVENT\n" : event.sequence() + ":" +
                        (event.type() == null ? "NULL_TYPE" : event.type().name()) + "\n";
                digest.update(line.getBytes(StandardCharsets.UTF_8));
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
