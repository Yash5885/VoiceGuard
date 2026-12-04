package com.voiceguard.engine;
import com.voiceguard.domain.AuditResult.Verdict;
import com.voiceguard.engine.SemanticAdvisor.*;
import com.voiceguard.engine.TranscriptScreening.Turn;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
class SemanticAdvisorTest {
    private final List<Turn> turns = List.of(new Turn(2, "Sample transcript"));
    @Test void offlineModeNeedsNoModel() {
        var advice = new SemanticAdvisor(new ObjectMapper(), "").advise(turns);
        assertFalse(advice.enabled());
        assertTrue(advice.findings().isEmpty());
        assertEquals("", advice.versionSuffix());
    }
    @Test void validModelRiskIsReviewOnlyAndDeduplicated() {
        var candidate = new Candidate(2, "COERCION");
        var findings = SemanticAdvisor.validate(new ModelResult(List.of(candidate,candidate)), turns);
        assertEquals(1, findings.size());
        assertEquals(Verdict.REVIEW, findings.getFirst().severity());
        assertEquals("MODEL_POSSIBLE_COERCION", findings.getFirst().code());
    }
    @Test void rejectsUnknownCategoryAndFabricatedEvidence() {
        assertThrows(IllegalArgumentException.class, () -> SemanticAdvisor.validate(new ModelResult(List.of(new Candidate(2,"PASS"))), turns));
        assertThrows(IllegalArgumentException.class, () -> SemanticAdvisor.validate(new ModelResult(List.of(new Candidate(999,"COERCION"))), turns));
    }
    @Test void emptyModelOutputDoesNotAssertSafety() {
        assertTrue(SemanticAdvisor.validate(new ModelResult(List.of()),turns).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> SemanticAdvisor.validate(new ModelResult(null),turns));
    }
}
