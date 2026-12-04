package com.voiceguard.api;

import com.voiceguard.domain.AuditResult;
import com.voiceguard.domain.CallEvent;
import com.voiceguard.persistence.AuditRepository.StoredAudit;
import com.voiceguard.service.AuditService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/audits")
public class AuditController {
    private final AuditService service;
    public AuditController(AuditService service) { this.service = service; }

    public record AuditRequest(
            @NotBlank @Size(max = 128) String callId,
            @NotNull @Size(max = 10000) List<CallEvent> events) { }

    public record AuditResponse(String callId, String scope, String policyVersion,
                                AuditResult.Verdict verdict,
                                List<AuditResult.Finding> findings) { }

    @PostMapping
    public AuditResponse audit(@Valid @RequestBody AuditRequest request) {
        return response(service.audit(request.callId(), request.events()));
    }

    @GetMapping("/{callId}")
    public AuditResponse get(@PathVariable String callId) {
        return response(service.get(callId));
    }

    private AuditResponse response(StoredAudit audit) {
        return new AuditResponse(audit.callId(), audit.scope(), audit.policyVersion(),
                audit.result().verdict(), audit.result().findings());
    }
}
