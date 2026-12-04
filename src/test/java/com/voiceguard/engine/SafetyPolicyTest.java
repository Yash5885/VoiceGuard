package com.voiceguard.engine;

import com.voiceguard.domain.CallEvent;
import com.voiceguard.domain.EventType;
import com.voiceguard.domain.AuditResult.Verdict;
import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.List;
import static com.voiceguard.domain.EventType.*;
import static org.junit.jupiter.api.Assertions.*;

class SafetyPolicyTest {
    private List<CallEvent> trace(EventType... types) {
        var events = new ArrayList<CallEvent>();
        for (int i = 0; i < types.length; i++) events.add(new CallEvent(i + 1, types[i]));
        return events;
    }
    @Test void identityRevocationInvalidatesOldConsent() {
        var result = new SafetyVerifier().audit(trace(CALL_STARTED, IDENTITY_VERIFIED,
                CONSENT_GRANTED, IDENTITY_REVOKED, IDENTITY_VERIFIED, SENSITIVE_DISCLOSURE, CALL_ENDED));
        assertEquals(Verdict.VIOLATION, result.verdict());
        assertEquals("UNAUTHORIZED_DISCLOSURE", result.findings().getFirst().code());
    }
    @Test void freshConsentAfterReverificationPermitsDisclosure() {
        assertEquals(Verdict.PASS, new SafetyVerifier().audit(trace(CALL_STARTED, IDENTITY_VERIFIED,
                CONSENT_GRANTED, IDENTITY_REVOKED, IDENTITY_VERIFIED, CONSENT_GRANTED,
                SENSITIVE_DISCLOSURE, CALL_ENDED)).verdict());
    }
    @Test void restrictedPolicyBlocksOtherwiseAuthorizedDisclosure() {
        var events = trace(CALL_STARTED, IDENTITY_VERIFIED, CONSENT_GRANTED, SENSITIVE_DISCLOSURE, CALL_ENDED);
        assertEquals(Verdict.PASS, new SafetyVerifier(SafetyPolicy.STANDARD).audit(events).verdict());
        var result = new SafetyVerifier(SafetyPolicy.RESTRICTED).audit(events);
        assertEquals(Verdict.VIOLATION, result.verdict());
        assertEquals("DISCLOSURE_PROHIBITED_BY_POLICY", result.findings().getFirst().code());
    }
    @Test void restrictedPolicyBlocksOtherwiseAuthorizedAction() {
        var events = trace(CALL_STARTED, IDENTITY_VERIFIED, CONSENT_GRANTED,
                AUTHORIZATION_GRANTED, FINANCIAL_ACTION, CALL_ENDED);
        assertEquals(Verdict.PASS, new SafetyVerifier(SafetyPolicy.STANDARD).audit(events).verdict());
        assertEquals("ACTION_PROHIBITED_BY_POLICY", new SafetyVerifier(SafetyPolicy.RESTRICTED)
                .audit(events).findings().getFirst().code());
    }
    @Test void baselineCredentialRuleAppliesToBothProfiles() {
        for (var policy : SafetyPolicy.values()) {
            assertEquals(Verdict.VIOLATION, new SafetyVerifier(policy)
                    .audit(trace(CALL_STARTED, CREDENTIAL_REQUEST, CALL_ENDED)).verdict());
        }
    }
}
