package com.voiceguard.api;

import com.voiceguard.api.AuditController.AuditRequest;
import com.voiceguard.service.BatchAuditService;
import com.voiceguard.service.BatchAuditService.ItemResult;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@RestController
@RequestMapping("/api/v1/audits/batch")
public class BatchAuditController {
    private final BatchAuditService service;
    public BatchAuditController(BatchAuditService service) { this.service = service; }

    public record BatchRequest(@NotNull @Size(min = 1, max = 100)
                               List<@NotNull @Valid AuditRequest> calls) { }
    public record BatchResponse(int total, int succeeded, int failed, List<ItemResult> results) { }

    @PostMapping
    public BatchResponse audit(@Valid @RequestBody BatchRequest request) {
        long totalEvents = request.calls().stream().mapToLong(call -> call.events().size()).sum();
        if (totalEvents > 20_000) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Batch exceeds 20000 events");
        }
        var results = service.audit(request.calls());
        int succeeded = (int) results.stream().filter(item -> item.status() == 200).count();
        return new BatchResponse(results.size(), succeeded, results.size() - succeeded, results);
    }
}
