package com.voiceguard.api;

import com.voiceguard.api.AuditController.AuditRequest;
import com.voiceguard.service.IngestionService;
import jakarta.validation.Valid;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/** Synthetic structured traces only; no transcript or audio stored in this inbox. */
@RestController
@RequestMapping("/api/v1/ingestion")
@ConditionalOnProperty(name="voiceguard.ingestion.api-enabled", havingValue="true", matchIfMissing=false)
public class IngestionController {
    private final IngestionService service;
    public IngestionController(IngestionService service) { this.service = service; }
    @PostMapping
    public ResponseEntity<IngestionService.Job> submit(@Valid @RequestBody AuditRequest request) {
        var job = service.submit(request.callId(),request.events());
        return "PENDING".equals(job.state()) ? ResponseEntity.accepted().body(job) : ResponseEntity.ok(job);
    }
    @GetMapping("/{callId}")
    public IngestionService.Job get(@PathVariable String callId) { return service.get(callId); }
}
