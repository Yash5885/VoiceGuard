package com.voiceguard.api;

import com.voiceguard.api.AuditController.AuditResponse;
import com.voiceguard.domain.CallEvent;
import com.voiceguard.engine.TranscriptScreening;
import com.voiceguard.engine.SemanticAdvisor;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import com.voiceguard.engine.TranscriptScreening.Turn;
import com.voiceguard.service.AuditService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/api/v1/audits/transcript")
public class TranscriptAuditController {
    private final AuditService service;
    private final SemanticAdvisor advisor;
    public TranscriptAuditController(AuditService service, SemanticAdvisor advisor) {
        this.service = service; this.advisor = advisor;
    }
    public record Request(@NotBlank @Size(max=128) String callId,
                          @NotNull @Size(max=10000) List<CallEvent> events,
                          @NotNull @Size(min=1, max=TranscriptScreening.MAX_TURNS) List<Turn> turns) { }

    @PostMapping
    public AuditResponse audit(@Valid @RequestBody Request request) {
        try { TranscriptScreening.validate(request.events(), request.turns()); }
        catch (IllegalArgumentException e) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid or unaligned transcript"); }
        // Model inference is outside the database transaction.
        var advice = advisor.advise(request.turns());
        var stored = service.auditTranscript(request.callId(), request.events(), request.turns(), advice);
        return new AuditResponse(stored.callId(), stored.scope(), stored.policyVersion(),
                stored.result().verdict(), stored.result().findings());
    }
}
