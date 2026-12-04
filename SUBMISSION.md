# Problem 4 – AI Voice Agent Safety & Invariant Verification

**Project:** VoiceGuard  
**Candidate Name:** Yash Aman  
**Institution & Roll Identifier:** VIT Bhopal University | 23BCE11558  
**GitHub Repository Link:** https://github.com/Yash5885/VoiceGuard  
**Target Commit Hash:** 0cdd53f (tested implementation; exact final documentation commit supplied with submission)

## 1. Problem Definition
Audit autonomous financial voice agents at 100,000 calls/day, distinguishing confirmed policy breaches from incomplete evidence. Guarantees apply to supplied structured events, not arbitrary speech or the truthfulness of upstream instrumentation.

## 2. Solution Approach with Use Case
Submit ordered call events synchronously or enqueue them durably for background verification. Optionally supply aligned agent utterances for contextual risk screening. Disclosure after consent revocation produces VIOLATION; incomplete evidence produces REVIEW unless a breach is already established. Persist and retrieve decisions by call ID. Deterministic rules take precedence over optional local model advice; text without detected risks still requires review.

## 3. User Interface Design
The React/TypeScript workspace offers event, transcript and batch inputs, persisted audit history, verdict filtering, a synthetic call simulator and guided evaluation examples. The production JAR serves the dashboard and API on one origin. Workspace identifiers are not authentication.

## 4. System Architecture & Technical Approach
Java 21/Spring Boot 4.1.3 implements an O(n) single-pass state machine with O(1) verification state, excluding findings. Identity, consent, lifecycle and single-use authorization govern state transitions. Standard and restricted policies are versioned. PostgreSQL 17 stores audit results and SHA-256 request fingerprints; JDBC transactions and unique call IDs prevent conflicting writes. Four synchronous batch workers use a bounded 128-task queue; each request admits up to 100 calls and 20,000 events. A separate PostgreSQL ingestion queue accepts structured events, bounds pending jobs at 1,000, uses row locking and processes audit persistence and completion transactionally. Recorded failures have bounded retries. Transcript screening normalizes text and uses adjacent-turn context; optional Ollama advice is disabled by default and cannot downgrade confirmed violations. Docker image digests and the npm lockfile pin the release environment.

## 5. Invariants, Concurrency & Edge Conditions
Standard policy requires current identity and consent for disclosure; financial actions additionally consume authorization once. Restricted policy prohibits both actions. Structured credential requests are prohibited. Identity revocation clears consent and authorization. Identical retries return existing decisions; conflicting input is rejected. Malformed evidence cannot certify safety. All 62 JUnit tests passed, including generated checks covering 9,500 seeded scenarios. Eight release smoke checks passed. A pending job survived application shutdown and restart and produced the expected violation in one attempt. Crash recovery during active processing was not separately measured.

## 6. Empirical Benchmarks & Performance Metrics
Windows/Ryzen 7 5800H, 16 logical cores, 15.86 GiB RAM; Docker 29.5.2, Compose 5.1.4, Java 21, PostgreSQL 17.12, Node 26.13.1 client. Local Docker release, structured events, fresh IDs, one sequential HTTP client, batches of 100, 100 warm-up calls excluded. At 1,000 calls: 1,103.42 calls/s. At 100,000: 971,423 events in 59.903 s, 1,669.37 calls/s, zero errors/mismatches; batch p50/p95/p99 56.974/78.102/92.966 ms. Six durable-ingestion rounds of 200 calls, eight clients each: 1,200 completed, zero errors/mismatches, 33.049 s summed round durations (36.31 calls/s excluding between-round overhead). Transcript development corpus (48 labelled synthetic examples): precision 88%, recall 91.67%, F1 89.8%; two missed risks, three false positives. Release rebuild plus smoke checks: 71.67 s with base images already downloaded; completely cold machine unmeasured.

## 7. Trade-Off Analysis & Scalability Limits
Average demand is 1.16 calls/s; 10× demand is 11.57 calls/s. Short synthetic runs exceed these averages but do not establish peak or sustained production capacity. At 10× data, index growth, database write I/O and retention dominate; under bursty arrivals, queue admission, worker polling and connection contention can limit throughput. Partition queued jobs, scale workers, batch writes where safe, apply backpressure and retention, and validate sustained latency before production. Durable ingestion currently accepts structured events only. Real-world transcript accuracy, trusted event provenance, production authentication and live model performance remain unvalidated. pgvector is provisioned but unused in verification.

## 8. AI Assistance Audit Log
ChatGPT (GPT-6.2) assisted with design, implementation, tests, UI, packaging and documentation. AI-generated logic initially retained consent after identity revocation; re-verification could permit disclosure using stale consent. We reproduced the trace, cleared consent on revocation and added a regression test. Automatic Compose shutdown also hung after successful checks; detached startup and a disposable evaluator corrected the workflow. Local human-executed logs substantiate reported tests and benchmarks.
