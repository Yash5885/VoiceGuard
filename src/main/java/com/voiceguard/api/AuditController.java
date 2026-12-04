package com.voiceguard.api;

import com.voiceguard.domain.AuditResult;
import com.voiceguard.domain.CallEvent;
import com.voiceguard.engine.SafetyVerifier;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Synchronous, stateless HTTP adapter for the structured-event verifier. */
@RestController
@RequestMapping("/api/v1/audits")
public class AuditController {
    private final SafetyVerifier verifier = new SafetyVerifier();

    public record AuditRequest(
            @NotBlank @Size(max = 128) String callId,
            @NotNull @Size(max = 10000) List<CallEvent> events) { }

    public record AuditResponse(String callId, String scope,
                                AuditResult.Verdict verdict,
                                List<AuditResult.Finding> findings) { }

    @PostMapping
    public AuditResponse audit(@Valid @RequestBody AuditRequest request) {
        AuditResult result = verifier.audit(request.events());
        return new AuditResponse(request.callId(), "STRUCTURED_EVENTS_ONLY",
                result.verdict(), result.findings());
    }
}
