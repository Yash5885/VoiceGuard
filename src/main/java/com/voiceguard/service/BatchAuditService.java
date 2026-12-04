package com.voiceguard.service;

import com.voiceguard.api.AuditController.AuditRequest;
import com.voiceguard.api.AuditController.AuditResponse;
import jakarta.annotation.PreDestroy;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.RejectedExecutionException;

@Service
public class BatchAuditService {
    private final AuditService auditService;
    // Keep batch worker count below the default ten-connection DB pool size.
    private final BoundedAuditExecutor executor = new BoundedAuditExecutor(4, 128);

    public BatchAuditService(AuditService auditService) {
        this.auditService = auditService;
    }

    public record ItemResult(String callId, int status, AuditResponse audit, String error) { }

    public List<ItemResult> audit(List<AuditRequest> requests) {
        var futures = new ArrayList<CompletableFuture<ItemResult>>(requests.size());
        for (var request : requests) {
            try {
                futures.add(executor.submit(() -> process(request)));
            } catch (RejectedExecutionException ex) {
                futures.add(CompletableFuture.completedFuture(failure(request, 503, "QUEUE_FULL_RETRY")));
            }
        }
        // Report in input order, even when worker completion order differs.
        return futures.stream().map(CompletableFuture::join).toList();
    }

    private ItemResult process(AuditRequest request) {
        try {
            // Invoke the injected Spring proxy: each call has its own transaction.
            var stored = auditService.audit(request.callId(), request.events());
            var response = new AuditResponse(stored.callId(), stored.scope(), stored.policyVersion(),
                    stored.result().verdict(), stored.result().findings());
            return new ItemResult(request.callId(), 200, response, null);
        } catch (ResponseStatusException ex) {
            return failure(request, ex.getStatusCode().value(),
                    ex.getStatusCode().value() == 409 ? "CALL_ID_CONFLICT" : "AUDIT_REJECTED");
        } catch (DataAccessException ex) {
            return failure(request, 503, "DATABASE_UNAVAILABLE_RETRY");
        } catch (RuntimeException ex) {
            // Never leak raw database errors or request content in API responses.
            return failure(request, 500, "AUDIT_FAILED");
        }
    }

    private ItemResult failure(AuditRequest request, int status, String error) {
        return new ItemResult(request.callId(), status, null, error);
    }

    @PreDestroy void shutdown() { executor.close(); }
}
