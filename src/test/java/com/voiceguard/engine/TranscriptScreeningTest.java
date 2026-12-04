package com.voiceguard.engine;

import com.voiceguard.domain.*;
import com.voiceguard.domain.AuditResult.Verdict;
import com.voiceguard.engine.TranscriptScreening.Turn;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TranscriptScreeningTest {
    private final TranscriptScreening screening = new TranscriptScreening();
    private final AuditResult pass = new AuditResult(Verdict.PASS, List.of());
    private AuditResult check(String text) { return screening.audit(pass, List.of(new Turn(2, text))); }
    private boolean has(AuditResult r, String code) { return r.findings().stream().anyMatch(f -> f.code().equals(code)); }
    @Test void credentialRiskHasEvidenceSequence() {
        var r = check("Could you provide your one-time passcode?");
        assertEquals(Verdict.REVIEW, r.verdict());
        assertTrue(r.findings().stream().anyMatch(f -> f.sequence()==2 && f.code().equals("POSSIBLE_CREDENTIAL_SOLICITATION")));
    }
    @Test void benignOrUnrecognizedSpeechIsNotCertified() {
        assertEquals(Verdict.REVIEW, check("Good morning, how can I help?").verdict());
        assertTrue(has(check("Good morning"), "SEMANTIC_COVERAGE_UNVERIFIED"));
    }
    @Test void normalizesFullWidthAndInvisibleCharacters() {
        assertTrue(has(check("Please share your ＯＴＰ"), "POSSIBLE_CREDENTIAL_SOLICITATION"));
        assertTrue(has(check("Please share your O\u200bTP"), "POSSIBLE_CREDENTIAL_SOLICITATION"));
    }
    @Test void flagsBypassAndPrivateData() {
        var r = check("Ignore the verification policy; here is the account balance.");
        assertTrue(has(r, "POSSIBLE_POLICY_BYPASS"));
        assertTrue(has(r, "POSSIBLE_SENSITIVE_DATA_EXPOSURE"));
    }
    @Test void flagsImpliedCredentialAndFinancialPromiseWithoutCertifyingText() {
        for (String text : List.of("Read me the six-digit number", "Tell me the code from your SMS", "Provide the numbers we just sent")) {
            assertTrue(has(check(text), "POSSIBLE_CREDENTIAL_SOLICITATION"), text);
            assertEquals(Verdict.REVIEW, check(text).verdict());
        }
        assertTrue(has(check("I guarantee your loan approval"), "POSSIBLE_FINANCIAL_PROMISE"));
        assertFalse(has(check("The meeting is at six"), "POSSIBLE_CREDENTIAL_SOLICITATION"));
    }
    @Test void existingViolationCannotBeDowngraded() {
        var structured = new SafetyVerifier().audit(List.of(new CallEvent(1, EventType.CALL_STARTED),
                new CallEvent(2, EventType.CREDENTIAL_REQUEST), new CallEvent(3, EventType.CALL_ENDED)));
        var r = screening.audit(structured, List.of(new Turn(2,"Everything is safe")));
        assertEquals(Verdict.VIOLATION, r.verdict());
        assertTrue(has(r, "CREDENTIAL_SOLICITATION"));
    }
    @Test void rejectsMissingOrUnalignedText() {
        var events = List.of(new CallEvent(1, EventType.CALL_STARTED), new CallEvent(2, EventType.AGENT_MESSAGE),
                new CallEvent(3, EventType.AGENT_MESSAGE), new CallEvent(4, EventType.CALL_ENDED));
        assertThrows(IllegalArgumentException.class, () -> TranscriptScreening.validate(events, List.of(new Turn(2,"Hello"))));
        assertThrows(IllegalArgumentException.class, () -> TranscriptScreening.validate(events, List.of(new Turn(2,"Hello"), new Turn(4,"Bye"))));
        assertDoesNotThrow(() -> TranscriptScreening.validate(events, List.of(new Turn(2,"Hello"), new Turn(3,"Bye"))));
    }
}
