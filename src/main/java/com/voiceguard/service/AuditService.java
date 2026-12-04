package com.voiceguard.service;

import com.voiceguard.domain.CallEvent;
import com.voiceguard.engine.SafetyVerifier;
import com.voiceguard.engine.SafetyPolicy;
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
        var existing = repository.findByCallId(callId);
        if (existing.isPresent()) return requireSameRequest(existing.get(), hash);
        var candidate = new StoredAudit(callId, hash, SCOPE, policy.version(), verifier.audit(events));
        if (repository.insertIfAbsent(candidate) == 1) return candidate;
        // A concurrent transaction won the insert. READ COMMITTED sees its committed row.
        return requireSameRequest(repository.findByCallId(callId).orElseThrow(), hash);
    }

    public StoredAudit get(String callId) {
        return repository.findByCallId(callId).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Audit not found"));
    }

    private StoredAudit requireSameRequest(StoredAudit stored, String hash) {
        if (!stored.requestHash().equals(hash)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Call ID already used with different events");
        }
        return stored;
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
