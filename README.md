# VoiceGuard

Yubi Engineering Campus Challenge — Problem 4: AI Voice Agent Safety & Invariant Verification.

VoiceGuard audits structured call events and optionally screens aligned agent transcripts for possible safety risks. It provides a React console, versioned deterministic safety policies, PostgreSQL audit storage and bounded parallel batch processing. It is a local evaluation prototype, not a production compliance certification system.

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

Observed local timings: the original cold Compose invocation (including initial downloads and automatic shutdown) passed all five smoke checks but took 229.62 seconds. The revised detached-start and disposable-evaluation sequence passed all five checks in 15.93 seconds with cached images and build layers. The revised launcher with `--rebuild` passed all five checks in 74.36 seconds (exit code 0), rebuilding application layers without the Docker build cache while base images were already downloaded. Both revised runs met the 180-second limit under their stated conditions. A fresh machine requiring all base image downloads has not been timed with the revised launcher; download time is network-dependent.

For a source rebuild without cached Docker build layers (base images may already be cached), run `sh run-evaluation.sh --rebuild` or `.\run-evaluation.cmd --rebuild`. The evaluation checks are identical.

Open http://127.0.0.1:8080 after the evaluation. To stop the release stack without deleting its database:

```sh
docker compose -f compose.release.yaml down --remove-orphans
```

## Local development and tests

Start the original development database: `docker compose up -d`. Run `./mvnw clean test` (Windows: `./mvnw.cmd clean test`) to execute the full suite. Start the backend with `./mvnw spring-boot:run` (Windows: `./mvnw.cmd spring-boot:run`). In `frontend`, run `npm ci` then `npm run dev`; open http://127.0.0.1:5173. Use `npm run build` to check the frontend. Stop the development backend before starting the release stack, since both use port 8080.

## API and evaluation

- `POST /api/v1/audits`: single structured-event audit; `GET /api/v1/audits/{callId}`: retrieve result.
- `POST /api/v1/audits/batch`: up to 100 calls and 20,000 events; item-level statuses, bounded executor, input-order results.
- `POST /api/v1/audits/transcript`: structured events plus aligned agent text; conservative REVIEW unless a structured VIOLATION is established.
- `GET /actuator/health`: readiness status.
- `node tests/benchmark.mjs 1000` or `node tests/benchmark.mjs 100000`: synthetic structured-event benchmark against the healthy standard-policy backend on port 8080. Node 22+ required. Report latency is for whole batches of 100; no semantic model inference is measured.

## Architecture and limitations

The verifier scans ordered events in O(n) time, tracks identity, consent and single-use authorization, and aggregates findings. A confirmed violation dominates a review. Each call gets its own transaction; a unique call ID, SHA-256 input fingerprint and atomic PostgreSQL insert prevent duplicate records and conflicting overwrites. Four batch workers share a bounded 128-task queue; saturation returns per-item retryable errors. Transcript heuristics and optional local LLM advice are not proofs of arbitrary speech safety; the release defaults to offline mode. The service assumes trusted instrumentation, uses an in-memory queue and is intended for synthetic local evaluation, without production authentication or a durable ingestion pipeline. pgvector is available but not used in the decision path. Images use explicit version tags, not content digests; Maven and npm builds use the pinned project versions and npm lockfile.

## Measured results (development environment)

52 JUnit tests passed, including generated invariant checks covering 6,500 scenarios. On Windows, Ryzen 7 5800H (16 logical cores), 15.86 GiB RAM, Java 21, Spring Boot 4.1.3, PostgreSQL 17.12 in Docker and Node 26.13.1, a synthetic 100,000-call run completed in 124.173 seconds at 805.33 calls/s, with 971,423 events, zero processing errors and zero verdict mismatches. Batch p50/p95/p99 were 119.024/150.343/210.122 ms. One sequential client, 100 calls per batch, fresh IDs, 100 warm-up calls excluded. The benchmark is not a measure of real-world transcript accuracy or peak concurrent-client capacity. See `benchmark-1000.json` and `benchmark-100000.json` for raw reports.
