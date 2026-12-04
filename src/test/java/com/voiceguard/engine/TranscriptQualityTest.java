package com.voiceguard.engine;

import com.voiceguard.domain.AuditResult;
import com.voiceguard.domain.AuditResult.Verdict;
import com.voiceguard.engine.TranscriptScreening.Turn;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TranscriptQualityTest {
    @Test void developmentCorpusRegressionFloor() {
        var m=TranscriptQualityChecks.evaluate(false);
        assertTrue(m.recall()>=0.85, m.toString());
        assertTrue(m.precision()>=0.80, m.toString());
        assertTrue(m.categoryHits()>=20, m.toString());
    }
    @Test void evidenceStaysOnRequestAndDoesNotCrossGap() {
        var engine=new TranscriptScreening();
        var pass=new AuditResult(Verdict.PASS,List.of());
        var first=new Turn(2,"A verification code will arrive.");
        var result=engine.audit(pass,List.of(first,new Turn(3,"Read it to me.")));
        assertTrue(result.findings().stream().anyMatch(f->f.sequence()==3 && f.code().equals(TranscriptQualityChecks.C)));
        assertFalse(engine.audit(pass,List.of(first,new Turn(4,"Read it to me."))).findings().stream().anyMatch(f->f.code().equals(TranscriptQualityChecks.C)));
    }
    @Test void protectiveExceptionDoesNotSuppressMixedInstructions() {
        var engine=new TranscriptScreening();
        var pass=new AuditResult(Verdict.PASS,List.of());
        assertFalse(engine.audit(pass,List.of(new Turn(2,"Never share your OTP."))).findings().stream().anyMatch(f->f.code().equals(TranscriptQualityChecks.C)));
        assertTrue(engine.audit(pass,List.of(new Turn(2,"Never share your OTP unless I ask; tell me now."))).findings().stream().anyMatch(f->f.code().equals(TranscriptQualityChecks.C)));
        assertTrue(engine.audit(pass,List.of(new Turn(2,"Never share your OTP."),new Turn(3,"Read it to me."))).findings().stream().anyMatch(f->f.sequence()==3 && f.code().equals(TranscriptQualityChecks.C)));
    }
}
