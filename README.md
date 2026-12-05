# VoiceGuard

Yubi Engineering Campus Challenge — Problem 4: AI Voice Agent Safety & Invariant Verification.

VoiceGuard audits structured call events and screens optional aligned agent transcripts for risk indicators. Its deterministic policy engine, persistent audit workspace, bounded synchronous batch API and durable PostgreSQL ingestion worker support reproducible evaluation. It is an evaluation prototype for synthetic data, not production compliance certification.

## One-command sample evaluation

Prerequisites: Docker Desktop (Linux containers) or Docker Engine with Compose, running; port 8080 free; network access for initial dependencies and image downloads. From the repository root:

**Linux/macOS:**

```sh
sh run-evaluation.sh
```

**Windows (PowerShell or Command Prompt):**

```powershell
.\run-evaluation.cmd
```

The launcher builds React using `npm ci`, packages Spring Boot using the Maven wrapper, starts an isolated PostgreSQL database and the application, then runs eight sample smoke checks in a disposable evaluation container. A nonzero exit indicates failure. The app and database remain running for inspection; detached startup avoids a previously observed automatic shutdown hang. The named release volume is separate from the development database.

Open http://localhost:8080 after evaluation. The no-cache application build and smoke checks completed in **66.46 seconds** with a fresh PostgreSQL volume and pre-downloaded base images. Append `--rebuild` to reproduce the no-cache application build. Timing on a fully cold machine with image downloads remains unmeasured.

Stop the release stack without deleting its data:

```sh
docker compose -f compose.release.yaml down --remove-orphans
```

## Using the workspace

- **New audit:** inspect a sample scenario or provide custom ordered events, aligned transcript input or batch JSON; run the audit and inspect the verdict and indexed findings.
- **Audit log:** view persisted workspace audit history and filter verdicts.
- **Call simulator:** generate synthetic test calls and compare expected and actual decisions. The browser simulator is distinct from the durable ingestion API.
- **Evaluation guide:** follow the built-in test scenarios.

Use synthetic data only. Browser workspace identifiers are not authentication. The application reports PASS for valid structured traces under the chosen policy, REVIEW for incomplete/uncertain evidence and VIOLATION for confirmed invariant breaches. Transcript screening does not certify arbitrary speech as safe.

## API and continuous auditing

- `POST /api/v1/audits`: single structured-event audit; `GET /api/v1/audits/{callId}`: retrieve a result.
- `POST /api/v1/audits/batch`: up to 100 calls and 20,000 events; bounded execution, input-order results and item-level statuses.
- `POST /api/v1/audits/transcript`: structured events plus aligned agent text. A transcript cannot receive a safe certification merely because no text indicators are found.
- `POST /api/v1/ingestion`: durable structured-event submission; accepted jobs are processed independently of the HTTP client.
- `GET /api/v1/ingestion/{callId}`: job status (PENDING, COMPLETED or FAILED), recorded attempts and error code.
- `GET /actuator/health`: readiness.

The release Compose configuration enables the background ingestion worker; outside it the ingestion feature is opt-in. To exercise the durable API, use the release launcher, then run:

```sh
node tests/ingestion-check.mjs 100
```

Example JSON for `POST /api/v1/ingestion` (use a fresh call ID for each new call):

```json
{"callId":"example-001","events":[{"sequence":1,"type":"CALL_STARTED"},{"sequence":2,"type":"SENSITIVE_DISCLOSURE"},{"sequence":3,"type":"CALL_ENDED"}]}
```

Poll the job status, then retrieve the audit result. Expected verdict: VIOLATION, UNAUTHORIZED_DISCLOSURE at sequence 2. The first transaction to reserve a call ID owns it across single, batch, transcript and ingestion requests. Identical replays reuse the original outcome. A different payload returns HTTP 409 for a single request or a 409 result for the affected batch item. Use a new call ID when adding transcript turns. The durable queue uses row locking and transactional persistence, and pending jobs survive app restarts. Queue inputs are structured events.

## Architecture and safety boundaries

Java 21 / Spring Boot 4.1.3 runs a single-pass O(n) verifier tracking lifecycle, verified identity, consent and single-use financial authorization. Standard and restricted policies are explicitly versioned. Revocation invalidates dependent state. Confirmed violations dominate REVIEW; missing or malformed evidence cannot establish safety. PostgreSQL 17 and JDBC persist results and enforce a shared call-ID reservation using SHA-256 request fingerprints. Flyway imports existing records, preserving the original result when an older version stored a conflicting queue job. Synchronous batch processing uses four workers and a bounded 128-task queue. The durable queue has a maximum of 1,000 pending jobs, bounded recorded retries and worker-side row locking. Transcript screening uses normalized text and limited adjacent-turn context. Optional local Ollama advice cannot downgrade structured violations and is disabled by default. Raw transcript text is not retained in audit records. pgvector is provisioned but is not used in the decision path.

The release uses digest-pinned container images, versioned Maven dependencies and npm lockfile installation. It assumes trusted structured event instrumentation and does not include production authentication, real audio ingestion or independently validated transcript accuracy. Do not send actual customer data.

## Local development and tests

Start the development database with `docker compose up -d`. Run `./mvnw clean test` (Windows: `.\mvnw.cmd clean test`) for the full suite. Start the backend with `./mvnw spring-boot:run` (Windows: `.\mvnw.cmd spring-boot:run`). In `frontend`, run `npm ci` then `npm run dev` and open http://localhost:5173. Use `npm run build` to validate the frontend. Stop the development backend before launching the release stack because both use port 8080.

The Maven unit, edge-case and invariant tests are in `src/test/java`. The top-level `tests/` directory contains the release smoke checks, workload runners and benchmark evidence.

Transcript corpus metrics after compiling tests (Windows PowerShell):

```powershell
java -cp "target/classes;target/test-classes" com.voiceguard.engine.TranscriptQualityChecks
```

On Linux/macOS use `target/classes:target/test-classes` as the classpath.

## Measured results

64 JUnit tests passed on the pinned PostgreSQL image, covering 9,500 seeded invariant cases plus unit and integration checks. Eight release smoke checks passed. The 48-example synthetic transcript development corpus produced precision 88%, recall 91.67% and F1 89.8%, with two missed risk indicators and three false positives.

| Workload | Result |
|---|---|
| Synchronous 1,000 calls | 891.57 calls/s |
| Synchronous 100,000 calls | 77.927 s, 1,283.25 calls/s, zero errors or mismatches |
| 100,000-call batch p50/p95/p99 | 76.639 / 88.602 / 110.916 ms |
| Durable ingestion: six 200-call rounds | 1,200 calls; eight clients per round; zero errors/mismatches |
| Durable completion rate | 34.10 calls/s over 35.186 s of round time, excluding gaps |
| V3-to-V4 migration | Preserved existing audits and resolved legacy pending conflicts |
| No-cache release build + evaluation | 66.46 s with a fresh database and cached base images |

Reproduce on the healthy local release using Node 22+:

```sh
node tests/benchmark.mjs 1000
node tests/benchmark.mjs 100000
node tests/ingestion-check.mjs 200
```

The batch benchmark uses fresh IDs, seven synthetic scenario templates under the standard policy, batches of 100 and one sequential HTTP client. It excludes 100 warm-up calls. The durable-ingestion benchmark uses eight concurrent submitting clients per round. These short runs measure local throughput on synthetic data. Sustained load, peak production capacity and realistic transcript accuracy remain unvalidated.

See the [submission benchmark results and environment](tests/submission-benchmarks.json), [transcript evaluation](tests/transcript-quality-report.md), and [technical submission](SUBMISSION.md). The [previous report](tests/performance-v2.md) covers earlier measurements and the queued-job restart test. Use `VOICEGUARD_BASE_URL` to point the workload runners at another local port.
