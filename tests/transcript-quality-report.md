# Transcript screening v2 versus v3

Development-set comparison; not a held-out validation study. The corpus was authored during the v3 development session and is kept in `src/test/java/com/voiceguard/engine/TranscriptQualityChecks.java`. The comparison uses the same 48 cases and labels for both versions. No model, network or database is used. Java 21.0.12.1 (Linux) compiled and ran both screening implementations and the shared corpus. Baseline source is Phase 17 commit `9b03600` (screening v2 unchanged from Phase 16); v3 is the upgrade source. The user should rerun the new test suite on their Windows environment.

A positive prediction means at least one specific `POSSIBLE_*` risk indicator, ignoring `SEMANTIC_COVERAGE_UNVERIFIED`. The expected category is evaluated separately. All 48 examples returned REVIEW for both versions; no text-only input is certified safe. This is indicator detection, not PASS/VIOLATION classification.

| Metric | v2 | v3 |
|---|---:|---:|
| True positives | 11 | 22 |
| False positives | 7 | 3 |
| False negatives | 13 | 2 |
| True negatives | 17 | 21 |
| Precision | 61.11% | 88.00% |
| Recall | 45.83% | 91.67% |
| F1 | 52.38% | 89.80% |
| Expected category detected | 11/24 | 22/24 |

Remaining false negatives: an indirect request for unspecified magic numbers and an indirect threat without a known coercion indicator. Remaining false positives: a denial of guaranteed returns, a neutral reference to an account number and advice to contact police. These are deliberately retained as evidence of limitations, not removed from the corpus. Other languages, euphemisms, quotations, conditional instructions and longer discourse are not comprehensively evaluated. The protective-notice rule is narrowly scoped; mixed statements and a contradictory request in an adjacent agent event are still flagged. The absence of a specific risk flag does not imply safety.

Reproduction on Windows after Maven tests:

```powershell
java -cp "target/classes;target/test-classes" com.voiceguard.engine.TranscriptQualityChecks
```

For an independent baseline comparison, compile the unchanged `TranscriptScreening.java` from the earlier commit with `AuditResult.java`, `CallEvent.java`, `EventType.java` and the current `TranscriptQualityChecks.java` into a separate class directory, then run its main class. Do not overwrite the current project files. The newer JUnit regression test is expected to fail against the old implementation; the shared standalone evaluator works with both.
