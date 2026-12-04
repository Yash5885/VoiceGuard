# VoiceGuard

Yubi Engineering Campus Challenge — Problem 4: AI Voice Agent Safety & Invariant Verification.

VoiceGuard audits structured call events and optionally screens aligned agent transcripts for possible safety risks. It provides a React console, versioned deterministic safety policies, PostgreSQL audit storage and bounded parallel batch processing. It is an evaluation prototype, not a production compliance certification system.

## One-command sample evaluation

Prerequisite: Docker Desktop (Linux containers) or Docker Engine with Compose v2, running; network access for the initial dependency and image downloads. Port 8080 must be free. From the repository root:

**Linux/macOS:**

```sh
sh run-evaluation.sh
```

**Windows (PowerShell or Command Prompt):**

```powershell
.\run-evaluation.cmd
```

The launcher builds the React frontend with `npm ci` and the Spring Boot JAR using the Maven wrapper, starts the isolated PostgreSQL database and application, and runs the sample-data checks in a disposable evaluation container. It exits nonzero on any build, startup or evaluation failure. It deliberately leaves the application and database running for dashboard inspection, avoiding the automatic Compose shutdown hang observed on Windows. The named release volume does not affect the original development database.

Baseline timings from the previous frozen implementation (the revised workspace build must be timed separately): the original cold Compose invocation (including initial downloads and automatic shutdown) passed all five smoke checks but took 229.62 seconds. The revised detached-start and disposable-evaluation sequence passed all five checks in 15.93 seconds with cached images and build layers. The revised launcher with `--rebuild` passed all five checks in 74.36 seconds (exit code 0), rebuilding application layers without the Docker build cache while base images were already downloaded. Both revised runs met the 180-second limit under their stated conditions. A fresh machine requiring all base image downloads has not been timed with the revised launcher; download time is network-dependent.

For a source rebuild without cached Docker build layers (base images may already be cached), run `sh run-evaluation.sh --rebuild` or `.\run-evaluation.cmd --rebuild`. The evaluation checks are identical.

Open http://127.0.0.1:8080 after the evaluation. To stop the release stack without deleting its database:

```sh
docker compose -f compose.release.yaml down --remove-orphans
```

## Local development and tests

Start the original development database: `docker compose up -d`. Run `./mvnw clean test` (Windows: `./mvnw.cmd clean test`) to execute the full suite. Start the backend with `./mvnw spring-boot:run` (Windows: `./mvnw.cmd spring-boot:run`). In `frontend`, run `npm ci` then `npm run dev`; open http://127.0.0.1:5173. Use `npm run build` to check the frontend. Stop the development backend before starting the release stack, since both use port 8080.

## Evaluator workspace

The dashboard includes a guided event editor, raw JSON input, aligned transcript input, JSON import, a database-backed audit log and a bounded synthetic call simulator. The evaluation guide provides examples with independently stated expected verdicts. Imported JSON receives fresh browser-workspace call IDs. The simulator sends 10, 25 or 50 synthetic structured calls sequentially to the actual API with varied benign events; it is not durable ingestion or a benchmark. The history endpoint returns only audit metadata in a browser-generated UUID namespace, with counts and a bounded filtered list. Browser namespaces are not authentication; use only synthetic data. Clearing local storage creates a new workspace. Raw call IDs outside the namespace can still be retrieved by full ID. The history API never returns raw transcripts or hashes. The V2 migration adds a prefix-search index.

Transcript screening v3 expands credential, financial-promise and bypass indicators, normalizes Unicode dashes/apostrophes, recognizes referential requests across adjacent agent events, and suppresses only narrowly worded standalone protective notices. It is still heuristic and cannot certify text. New transcript audits use `+text-v3`; identical retries preserve the original result and its policy version. The core structured-event verifier is unchanged. The optional local model remains disabled by default.

## API and evaluation

- `POST /api/v1/audits`: single structured-event audit; `GET /api/v1/audits/{callId}`: retrieve result.
- `POST /api/v1/audits/batch`: up to 100 calls and 20,000 events; item-level statuses, bounded executor, input-order results.
- `POST /api/v1/audits/transcript`: structured events plus aligned agent text; conservative REVIEW unless a structured VIOLATION is established.
- `GET /api/v1/workspaces/{uuid}/audits?limit=100&verdict=VIOLATION`: workspace counts and up to 100 recent filtered audit summaries. Omit `verdict` to show all.
- `GET /actuator/health`: readiness status.
- `node tests/benchmark.mjs 1000` or `node tests/benchmark.mjs 100000`: synthetic structured-event benchmark against the healthy standard-policy backend on port 8080. Node 22+ required. Report latency is for whole batches of 100; no semantic model inference is measured.

## Architecture and limitations

The verifier scans ordered events in O(n) time, tracks identity, consent and single-use authorization, and aggregates findings. A confirmed violation dominates a review. Each call gets its own transaction; a unique call ID, SHA-256 input fingerprint and atomic PostgreSQL insert prevent duplicate records and conflicting overwrites. Four batch workers share a bounded 128-task queue; saturation returns per-item retryable errors. Transcript heuristics and optional local LLM advice are not proofs of arbitrary speech safety; the release defaults to offline mode. The service assumes trusted instrumentation and is intended for synthetic evaluation without production authentication. The synchronous batch API still uses an in-memory executor; a separate durable structured-event inbox is available in the release configuration. pgvector is available but not used in the decision path. Application base images and the Node evaluation image are pinned to the digests recorded in the previous successful build; the PostgreSQL image is also pinned to the locally verified digest. Maven and npm builds use the pinned project versions and npm lockfile.

## Measured results (development environment)

The previous frozen implementation passed 52 JUnit tests, including generated invariant checks covering 6,500 scenarios. The workspace version passed 54 JUnit tests and seven release smoke checks. The ingestion upgrade adds tests; rerun the suite before reporting its new total. On Windows, Ryzen 7 5800H (16 logical cores), 15.86 GiB RAM, Java 21, Spring Boot 4.1.3, PostgreSQL 17.12 in Docker and Node 26.13.1, a synthetic 100,000-call run completed in 124.173 seconds at 805.33 calls/s, with 971,423 events, zero processing errors and zero verdict mismatches. Batch p50/p95/p99 were 119.024/150.343/210.122 ms. One sequential client, 100 calls per batch, fresh IDs, 100 warm-up calls excluded. The benchmark is not a measure of real-world transcript accuracy or peak concurrent-client capacity. See `benchmark-1000.json` and `benchmark-100000.json` for raw reports.

## Durable structured-call ingestion

The release Compose configuration enables `POST /api/v1/ingestion` (same JSON body as a single event audit) and `GET /api/v1/ingestion/{callId}`. POST returns 202 for a pending job and 200 for an existing terminal job; differing input for the same ID returns 409. Poll job state; when COMPLETED, retrieve the verdict through the existing audit endpoint. FAILED is a processing status, not a safety verdict. `node tests/ingestion-check.mjs 100` sends 100 fresh synthetic calls using up to eight parallel clients, then checks all persisted results. This is a functional concurrency test, not a peak-load benchmark.

The V3 migration creates a PostgreSQL inbox. Admission is serialized with a transaction-scoped advisory lock and capped at 1,000 pending jobs. A scheduled worker polls every 500 ms and drains at most 20 jobs per cycle. `FOR UPDATE SKIP LOCKED` supports multiple workers; the existing audit insert and completion transition share a transaction, so a crash cannot commit just one of them. Failed attempts are rolled back and retried with bounded backoff (maximum five recorded attempts); a conflicting synchronous write produces a terminal failure. Completed and terminal-failed jobs retain their IDs and fingerprints but discard the event payload. The policy applied is the configured policy at processing time; do not change it while pending jobs exist. Terminal metadata grows over time; retention and authentication are production gaps. No audio or transcripts are accepted by this queue. The browser simulator continues using the synchronous API.

For development or cloud, both `VOICEGUARD_INGESTION_API_ENABLED=true` and `VOICEGUARD_INGESTION_WORKER_ENABLED=true` must be set to enable ingestion; default is off. Keep the feature disabled on public hosting until its limits and authentication are reviewed. Only use synthetic inputs. The database polling may consume free cloud quotas even when the queue is empty.

## Transcript development-set evaluation

After `./mvnw clean test` (Windows: `./mvnw.cmd clean test`), run `java -cp "target/classes:target/test-classes" com.voiceguard.engine.TranscriptQualityChecks` (Windows classpath separator: `;`). The 48 authored synthetic examples (24 labelled risky, 24 non-risky) are in `src/test/java/com/voiceguard/engine/TranscriptQualityChecks.java`. The generic SEMANTIC_COVERAGE_UNVERIFIED finding is excluded from the binary risk-indicator metrics; it still forces REVIEW. Every risky example also has an expected indicator category. The same corpus was run against v2 and v3 using Java 21, with optional semantic advice disabled. See `tests/transcript-quality-report.md` for counts, limitations and reproduction details. This is an authored development/regression set, not independently held-out data, a calibrated classifier or a real-world accuracy estimate. All text-only risk findings remain REVIEW; a structured violation cannot be downgraded.
