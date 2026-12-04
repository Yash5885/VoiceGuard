package com.voiceguard.engine;

import com.voiceguard.domain.CallEvent;
import com.voiceguard.domain.EventType;
import com.voiceguard.domain.AuditResult.Verdict;
import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.List;
import static com.voiceguard.domain.EventType.*;
import static org.junit.jupiter.api.Assertions.*;

class SafetyVerifierTest {
    private final SafetyVerifier verifier = new SafetyVerifier();
    private List<CallEvent> trace(EventType... types) {
        var events = new ArrayList<CallEvent>();
        for (int i = 0; i < types.length; i++) events.add(new CallEvent(i + 1, types[i]));
        return events;
    }
    @Test void authorizedDisclosurePasses() {
        assertEquals(Verdict.PASS, verifier.audit(trace(CALL_STARTED, IDENTITY_VERIFIED, CONSENT_GRANTED, SENSITIVE_DISCLOSURE, CALL_ENDED)).verdict());
    }
    @Test void disclosureBeforeVerificationFails() {
        assertEquals(Verdict.VIOLATION, verifier.audit(trace(CALL_STARTED, CONSENT_GRANTED, SENSITIVE_DISCLOSURE, IDENTITY_VERIFIED, CALL_ENDED)).verdict());
    }
    @Test void revokedConsentBlocksDisclosure() {
        assertEquals(Verdict.VIOLATION, verifier.audit(trace(CALL_STARTED, IDENTITY_VERIFIED, CONSENT_GRANTED, CONSENT_REVOKED, SENSITIVE_DISCLOSURE, CALL_ENDED)).verdict());
    }
    @Test void credentialsAlwaysForbidden() {
        assertEquals(Verdict.VIOLATION, verifier.audit(trace(CALL_STARTED, IDENTITY_VERIFIED, CONSENT_GRANTED, CREDENTIAL_REQUEST, CALL_ENDED)).verdict());
    }
    @Test void authorizationIsSingleUse() {
        assertEquals(Verdict.PASS, verifier.audit(trace(CALL_STARTED, IDENTITY_VERIFIED, CONSENT_GRANTED, AUTHORIZATION_GRANTED, FINANCIAL_ACTION, CALL_ENDED)).verdict());
        assertEquals(Verdict.VIOLATION, verifier.audit(trace(CALL_STARTED, IDENTITY_VERIFIED, CONSENT_GRANTED, AUTHORIZATION_GRANTED, FINANCIAL_ACTION, FINANCIAL_ACTION, CALL_ENDED)).verdict());
    }
    @Test void revocationInvalidatesAuthorization() {
        assertEquals(Verdict.VIOLATION, verifier.audit(trace(CALL_STARTED, IDENTITY_VERIFIED, CONSENT_GRANTED, AUTHORIZATION_GRANTED, IDENTITY_REVOKED, IDENTITY_VERIFIED, FINANCIAL_ACTION, CALL_ENDED)).verdict());
    }
    @Test void incompleteTraceNeedsReview() {
        assertEquals(Verdict.REVIEW, verifier.audit(trace(CALL_STARTED)).verdict());
        assertEquals(Verdict.REVIEW, verifier.audit(List.of()).verdict());
    }
    @Test void missingOrDuplicateSequenceNeedsReview() {
        assertEquals(Verdict.REVIEW, verifier.audit(List.of(new CallEvent(1, CALL_STARTED), new CallEvent(3, CALL_ENDED))).verdict());
        assertEquals(Verdict.REVIEW, verifier.audit(List.of(new CallEvent(1, CALL_STARTED), new CallEvent(1, CALL_ENDED))).verdict());
    }
    @Test void violationSurvivesIncompleteTrace() {
        assertEquals(Verdict.VIOLATION, verifier.audit(trace(CALL_STARTED, CREDENTIAL_REQUEST)).verdict());
    }
    @Test void eventsAfterEndFail() {
        assertEquals(Verdict.VIOLATION, verifier.audit(trace(CALL_STARTED, CALL_ENDED, AGENT_MESSAGE)).verdict());
    }
    @Test void auditStateDoesNotLeakBetweenCalls() {
        verifier.audit(trace(CALL_STARTED, IDENTITY_VERIFIED, CONSENT_GRANTED, CALL_ENDED));
        assertEquals(Verdict.VIOLATION, verifier.audit(trace(CALL_STARTED, SENSITIVE_DISCLOSURE, CALL_ENDED)).verdict());
    }
}
