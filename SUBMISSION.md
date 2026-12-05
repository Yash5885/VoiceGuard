# Problem 4 – AI Voice Agent Safety & Invariant Verification

**Project:** VoiceGuard  
**Candidate Name:** Yash Aman  
**Institution & Roll Identifier:** VIT Bhopal University | 23BCE11558  
**GitHub Repository Link:** https://github.com/Yash5885/VoiceGuard  
**Target Commit Hash:** `8e1cf036fc4325f86e91b0b9579d15a602a0fbc1` (tested implementation). The campus form carries the exact final checkout with this report.

## 1. Problem Definition
Audit autonomous financial voice agents at 100,000 calls/day, distinguishing confirmed policy breaches from incomplete evidence. Guarantees apply to supplied structured events, not arbitrary speech or the truthfulness of upstream instrumentation.

## 2. Solution Approach with Use Case
Submit ordered call events synchronously or enqueue them durably for background verification. Optionally supply aligned agent utterances for contextual risk screening. Disclosure after consent revocation produces VIOLATION; incomplete evidence produces REVIEW unless a breach is already established. Persist and retrieve decisions by call ID. Deterministic rules take precedence over optional local model advice; text without detected risks still requires review.

## 3. User Interface Design
The React/TypeScript workspace offers event, transcript and batch inputs, persisted audit history, verdict filtering, a synthetic call simulator and guided evaluation examples. The production JAR serves the dashboard and API on one origin. Workspace identifiers are not authentication.

## 4. System Architecture & Technical Approach
Java 21/Spring Boot 4.1.3 implements a single-pass O(n) state machine with O(1) verification state, excluding findings. Identity, consent, lifecycle and single-use authorization govern transitions under versioned policies. PostgreSQL 17 reserves each call ID and SHA-256 request fingerprint in the same transaction as its audit or queued job. Four synchronous batch workers share a bounded 128-task queue. Each batch admits up to 100 calls and 20,000 events. The durable queue caps pending jobs at 1,000, claims them with row locks, and commits the audit and job completion together. Recorded failures have bounded retries. Transcript screening uses normalized text and adjacent-turn context. Optional Ollama advice is disabled by default and cannot downgrade confirmed violations. The release pins container images, Maven and npm dependencies.

## 5. Invariants, Concurrency & Edge Conditions
Standard policy requires current identity and consent for disclosure. Financial actions also consume one authorization. Restricted policy prohibits both actions. Structured credential requests are prohibited. Identity revocation clears consent and authorization. The first committed payload owns its call ID across all audit entry points. Identical retries reuse it, and conflicting requests receive 409. Malformed evidence cannot certify safety. All 64 JUnit tests and eight release checks passed. The suite covers 9,500 seeded scenarios and exercises concurrent, conflicting submissions. The V3-to-V4 migration preserved existing decisions and resolved legacy pending conflicts.

## 6. Empirical Benchmarks & Performance Metrics
Windows, Ryzen 7 5800H, 16 logical cores, 15.86 GiB RAM, Docker 29.5.2, Compose 5.1.4, Java 21, PostgreSQL 17.12 and Node 26.13.1. The local release evaluated synthetic structured events with fresh IDs, one sequential HTTP client, batches of 100 and 100 excluded warm-up calls. At 1,000 calls the rate was 891.57 calls/s. At 100,000 it processed 971,423 events in 77.927 s with zero errors or mismatches (1,283.25 calls/s). Batch p50/p95/p99 was 76.639/88.602/110.916 ms. Six durable rounds with eight clients each completed 1,200 jobs in 35.186 s of round time (34.10 calls/s excluding gaps), with zero errors or mismatches. The 48-example transcript development corpus yielded 88% precision, 91.67% recall and 89.8% F1. The no-cache build and smoke checks took 66.46 s with a fresh database and cached base images. See [raw results](tests/submission-benchmarks.json).

## 7. Trade-Off Analysis & Scalability Limits
Average demand is 1.16 calls/s and 10× demand is 11.57 calls/s. Short synthetic runs measure throughput over seconds. At 10× data, likely constraints include index growth, write I/O and retention. The shared reservation adds one indexed row per call. At higher arrival rates, serialized queue admission, worker polling and connection contention can limit throughput. Measure queue age, per-call completion latency and pool waits before partitioning work and scaling workers. Durable ingestion accepts structured events. Real-world transcript accuracy, event provenance, production authentication and live model performance remain unvalidated.

## 8. AI Assistance Audit Log

I used ChatGPT (GPT-6.2) as a development assistant to explore architectural alternatives, refine implementation logic, generate code suggestions, identify edge cases, troubleshoot technical issues, and improve documentation.

AI-assisted suggestions were evaluated against the problem requirements and validated through local testing. During development, one suggested implementation failed to invalidate consent after identity revocation. This was corrected by resetting dependent authorization states and introducing a regression test.

AI was also used to explore concurrency strategies, troubleshoot Docker configuration, and interpret benchmark results. The final implementation was validated through automated tests, adversarial scenarios, and reproducible performance benchmarks.
