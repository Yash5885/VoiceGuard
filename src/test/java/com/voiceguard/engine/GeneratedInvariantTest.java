package com.voiceguard.engine;

import org.junit.jupiter.api.Test;

class GeneratedInvariantTest {
    @Test void disclosureMatchesIndependentTemporalOracle() { GeneratedInvariantChecks.disclosureOracle(); }
    @Test void authorizationCannotBeReused() { GeneratedInvariantChecks.singleUseAuthorization(); }
    @Test void insertedCredentialRequestIsAlwaysDetected() { GeneratedInvariantChecks.credentialInsertion(); }
    @Test void malformedTraceCannotBeCertifiedOrEraseViolation() { GeneratedInvariantChecks.corruptedSuffix(); }
    @Test void untrustedSpeechCannotCertifySafetyOrEraseEvidence() { GeneratedInvariantChecks.untrustedTranscript(); }
}
