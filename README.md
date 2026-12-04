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

Open http://localhost:8080 after evaluation. Latest measured no-cache application rebuild plus smoke checks: **71.67 seconds**, exit 0, with base images already downloaded. A fully cold machine requiring all image downloads has not been timed. To reproduce the no-cache application rebuild, append `--rebuild` to the launcher. The three-minute target was met in the measured environment; download times vary by network.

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

Poll the job status, then retrieve the audit result. Expected verdict: VIOLATION, UNAUTHORIZED_DISCLOSURE at sequence 2. Identical replays are idempotent; a different payload under the same call ID is rejected. The durable queue bounds pending jobs and uses database row locking and transactional persistence; pending jobs survive app restarts. It currently accepts structured events, not full audio or transcripts.

## Architecture and safety boundaries

Java 21 / Spring Boot 4.1.3 runs a single-pass O(n) verifier tracking lifecycle, verified identity, consent and single-use financial authorization. Standard and restricted policies are explicitly versioned. Revocation invalidates dependent state. Confirmed violations dominate REVIEW; missing or malformed evidence cannot establish safety. PostgreSQL 17 / JDBC persists results with unique call IDs and SHA-256 fingerprints; Flyway applies schema migrations. Synchronous batch processing uses four workers and a bounded 128-task queue. The separate durable queue has a maximum of 1,000 pending jobs, bounded recorded retries and worker-side row locking. Transcript screening uses normalized text and limited adjacent-turn context. Optional local Ollama advice cannot downgrade structured violations and is disabled by default. Raw transcript text is not retained in audit records. pgvector is provisioned but is not used in the decision path.

The release uses digest-pinned container images, versioned Maven dependencies and npm lockfile installation. It assumes trusted structured event instrumentation and does not include production authentication, real audio ingestion or independently validated transcript accuracy. Do not send actual customer data.

## Local development and tests

Start the development database with `docker compose up -d`. Run `./mvnw clean test` (Windows: `.\mvnw.cmd clean test`) for the full suite. Start the backend with `./mvnw spring-boot:run` (Windows: `.\mvnw.cmd spring-boot:run`). In `frontend`, run `npm ci` then `npm run dev` and open http://localhost:5173. Use `npm run build` to validate the frontend. Stop the development backend before launching the release stack because both use port 8080.

Transcript corpus metrics after compiling tests (Windows PowerShell):

```powershell
java -cp "target/classes;target/test-classes" com.voiceguard.engine.TranscriptQualityChecks
```

On Linux/macOS use `target/classes:target/test-classes` as the classpath.

## Measured results — final implementation

62 JUnit tests passed, covering 9,500 seeded generated invariant cases plus other unit and integration checks; eight release smoke checks passed. The 48-example synthetic transcript development corpus produced precision 88%, recall 91.67%, F1 89.8%, with two missed risk indicators and three false positives.

| Workload | Result |
|---|---|
| Synchronous 1,000 calls | 1,103.42 calls/s |
| Synchronous 100,000 calls | 59.903 s; 1,669.37 calls/s; zero errors/mismatches |
| 100,000-call batch p50/p95/p99 | 56.974 / 78.102 / 92.966 ms |
| Durable ingestion: six 200-call rounds | 1,200 calls; eight clients per round; zero errors/mismatches |
| Durable completion rate | 36.31 calls/s, summed round durations excluding gaps |
| Queued-job restart recovery | Verified with expected violation |
| No-cache release build + evaluation | 71.67 s; base images already downloaded |

Reproduce on the healthy local release using Node 22+:

```sh
node tests/benchmark.mjs 1000 benchmark-v2-1000.json
node tests/benchmark.mjs 100000 benchmark-v2-100000.json
node tests/ingestion-check.mjs 200
```

The batch benchmark uses fresh IDs, standard-policy structured events, batches of 100 and one sequential HTTP client. It excludes 100 warm-up calls. The ingestion benchmark is a distinct short-duration concurrent workload. These results exceed average 100,000/day demand but are not a proof of sustained or peak capacity, real transcript accuracy or hosted performance.

See [performance and environment details](tests/performance-v2.md), [ingestion results](tests/ingestion-benchmark-v2.json), [transcript evaluation](tests/transcript-quality-report.md), and [technical submission](SUBMISSION.md). Current raw batch reports: `benchmark-v2-1000.json`, `benchmark-v2-100000.json`. The earlier `benchmark-1000.json` and `benchmark-100000.json` are historical results from the original version.
