# Problem 4 – AI Voice Agent Safety & Invariant Verification

**Project:** VoiceGuard  
**Candidate Name:** Yash Aman  
**Institution & Roll Identifier:** VIT Bhopal University | [23BCE11558]  
**GitHub Repository Link:** [https://github.com/Yash5885/VoiceGuard]  
**Target Commit Hash:** [a7ca4fa] (frozen implementation; final documentation-only submission commit is supplied separately)

## 1. Problem Definition
Audit autonomous financial voice agents at 100,000 calls/day for policy breaches. VoiceGuard distinguishes confirmed violations from incomplete evidence and preserves reproducible, policy-versioned decisions. Its formal guarantees concern supplied structured events, not arbitrary speech or the truthfulness of upstream instrumentation.

## 2. Solution Approach with Use Case
An operator submits ordered events and, optionally, aligned agent utterances. The engine validates lifecycle and authorization transitions, screens text for risk indicators, and optionally receives advisory findings from a local Ollama model. For example, disclosure after consent revocation yields VIOLATION; missing termination yields REVIEW unless a violation is already established. Transcript results conservatively require review when no structured violation exists. Results are persisted and retrieved by call ID. Deterministic verification takes precedence over model advice to avoid nondeterministic safety certification.

## 3. User Interface Design
The React/TypeScript dashboard supports event, transcript and batch audits, result lookup, health monitoring, synthetic test scenarios, session counts and event-indexed findings. The production JAR serves the compiled dashboard on the same origin as the API.

## 4. System Architecture & Technical Approach
Java 21/Spring Boot 4.1.3 implements a single-pass finite-state verifier. State comprises lifecycle, verified identity, consent and single-use financial authorization. For n events, verification takes O(n) time and O(1) state space excluding O(n) findings. Standard and restricted policy profiles have explicit versions. PostgreSQL 17 stores verdicts, findings, scope and SHA-256 request fingerprints; Flyway manages schema changes. JDBC transactions and a unique call ID enforce atomic persistence. Four workers and a bounded 128-task queue constrain batch concurrency. Each batch admits at most 100 calls and 20,000 events. Transcript screening uses normalized text; optional model advice cannot downgrade violations. Docker and locked frontend dependencies support repeatable evaluation.

## 5. Invariants, Concurrency & Edge Conditions
Sensitive disclosure requires current verified identity and consent under standard policy. Financial actions additionally consume authorization once; restricted policy prohibits both actions. Credential solicitation is prohibited in structured events. Identity revocation clears consent and authorization; consent revocation clears authorization. Identical retries retrieve the existing decision; conflicting input returns 409, including concurrent races. Invalid sequence/lifecycle evidence cannot certify a safe trace. Queue saturation is explicit and retryable. All 52 JUnit tests passed, including five generated invariant tests exercising 6,500 seeded scenarios (revocations, authorization reuse, credential requests, malformed sequences and untrusted transcript instructions).

## 6. Empirical Benchmarks & Performance Metrics
Windows, Ryzen 7 5800H, 16 logical cores, 15.86 GiB RAM; Java 21, PostgreSQL 17.12 (Docker), Node 26.13.1. Synthetic standard-policy structured traces, fresh IDs, one sequential HTTP client, batches of 100, 100 warm-up calls excluded. At 1,000 calls: 892.97 calls/s. At 100,000 calls: 971,423 events in 124.173 s, 805.33 calls/s, zero errors/mismatches (28,572 PASS, 14,286 REVIEW, 57,142 VIOLATION). Batch p50/p95/p99: 119.024/150.343/210.122 ms across 1,000 batches. Raw JSON reports accompany the repository. Revised one-command release smoke tests passed in 15.93 s cached and 74.36 s without cached application build layers (base images downloaded). Original cold invocation took 229.62 s including downloads and shutdown; revised fully cold execution remains unmeasured.

## 7. Trade-Off Analysis & Scalability Limits
Daily average demand is 1.16 calls/s; 10× is 11.57 calls/s. The measured synthetic run exceeds both, but does not establish peak concurrent-client or real transcript capacity. At 10× data volume, database write I/O, indexes, connection pool contention and retention become concerns; at bursty 10× traffic, bounded queues may reject work. Use durable partitioned ingestion, horizontally scaled stateless workers, bounded retries and retention policies. Model latency/availability requires separate evaluation. Current queue is non-durable; authentication, trusted event provenance and live-model accuracy remain production gaps. pgvector is provisioned but unused in verification.

## 8. AI Assistance Audit Log
ChatGPT (GPT-6.2) assisted with implementation, tests, dashboard and packaging. An AI-generated verifier initially cleared identity and authorization on identity revocation but retained stale consent. Re-verification could therefore authorize disclosure without fresh consent, contrary to the chosen policy. We reproduced the sequence, invalidated consent on identity revocation and added a regression test. The initial Compose automatic shutdown also hung despite passing checks; detached startup and a disposable evaluator fixed the launch workflow. Human execution of the test suite and benchmark logs provides the reported evidence.
