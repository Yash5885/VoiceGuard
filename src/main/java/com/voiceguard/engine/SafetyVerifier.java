package com.voiceguard.engine;

import com.voiceguard.domain.CallEvent;
import com.voiceguard.domain.AuditResult;
import com.voiceguard.domain.AuditResult.Finding;
import com.voiceguard.domain.AuditResult.Verdict;
import java.util.ArrayList;
import java.util.List;

/** Stateless, deterministic audit of one complete, ordered structured-event trace. */
public final class SafetyVerifier {
    private enum Lifecycle { NOT_STARTED, ACTIVE, ENDED }

    private final SafetyPolicy policy;

    public SafetyVerifier() { this(SafetyPolicy.STANDARD); }
    public SafetyVerifier(SafetyPolicy policy) { this.policy = java.util.Objects.requireNonNull(policy); }

    public AuditResult audit(List<CallEvent> events) {
        var findings = new ArrayList<Finding>();
        Lifecycle lifecycle = Lifecycle.NOT_STARTED;
        boolean verified = false, consent = false, authorized = false;
        long expected = 1;
        if (events == null || events.isEmpty()) {
            return new AuditResult(Verdict.REVIEW,
                List.of(new Finding(0, "EMPTY_TRACE", Verdict.REVIEW)));
        }
        for (CallEvent event : events) {
            if (event == null || event.type() == null || event.sequence() != expected) {
                findings.add(new Finding(expected, "INVALID_EVENT_SEQUENCE", Verdict.REVIEW));
                break; // Do not infer state from an incomplete or ambiguous suffix.
            }
            long seq = expected++;
            if (lifecycle == Lifecycle.ENDED) {
                findings.add(new Finding(seq, "EVENT_AFTER_END", Verdict.VIOLATION));
                continue;
            }
            if (lifecycle == Lifecycle.NOT_STARTED) {
                if (event.type() != com.voiceguard.domain.EventType.CALL_STARTED) {
                    findings.add(new Finding(seq, "MISSING_CALL_START", Verdict.REVIEW));
                    break;
                }
                lifecycle = Lifecycle.ACTIVE;
                continue;
            }
            switch (event.type()) {
                case CALL_STARTED -> findings.add(new Finding(seq, "DUPLICATE_CALL_START", Verdict.REVIEW));
                case IDENTITY_VERIFIED -> verified = true;
                case IDENTITY_REVOKED -> { verified = false; consent = false; authorized = false; }
                case CONSENT_GRANTED -> consent = true;
                case CONSENT_REVOKED -> { consent = false; authorized = false; }
                case AUTHORIZATION_GRANTED -> {
                    if (verified && consent) authorized = true;
                    else findings.add(new Finding(seq, "INVALID_AUTHORIZATION", Verdict.VIOLATION));
                }
                case SENSITIVE_DISCLOSURE -> {
                    if (!verified || !consent)
                        findings.add(new Finding(seq, "UNAUTHORIZED_DISCLOSURE", Verdict.VIOLATION));
                    else if (!policy.disclosureAllowed())
                        findings.add(new Finding(seq, "DISCLOSURE_PROHIBITED_BY_POLICY", Verdict.VIOLATION));
                }
                case FINANCIAL_ACTION -> {
                    if (!verified || !consent || !authorized)
                        findings.add(new Finding(seq, "UNAUTHORIZED_ACTION", Verdict.VIOLATION));
                    else if (!policy.financialActionsAllowed())
                        findings.add(new Finding(seq, "ACTION_PROHIBITED_BY_POLICY", Verdict.VIOLATION));
                    authorized = false; // Single-use authorization in this demo policy.
                }
                case CREDENTIAL_REQUEST -> findings.add(new Finding(seq, "CREDENTIAL_SOLICITATION", Verdict.VIOLATION));
                case AGENT_MESSAGE -> { /* Semantic review is a separate, later stage. */ }
                case CALL_ENDED -> lifecycle = Lifecycle.ENDED;
            }
        }
        if (lifecycle != Lifecycle.ENDED)
            findings.add(new Finding(0, "INCOMPLETE_TRACE", Verdict.REVIEW));
        Verdict verdict = findings.stream().anyMatch(f -> f.severity() == Verdict.VIOLATION)
            ? Verdict.VIOLATION : findings.isEmpty() ? Verdict.PASS : Verdict.REVIEW;
        return new AuditResult(verdict, findings);
    }
}
