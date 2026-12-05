# VoiceGuard: baseline before shared call-ID reservations

Measured on 5 December 2026 (IST), implementation `0cdd53f`. These historical results use local synthetic data. See the [submission benchmark results](submission-benchmarks.json) for the measured release with shared call-ID reservations.

## Environment

- Windows host; AMD Ryzen 7 5800H, 16 logical cores, 15.86 GiB RAM.
- Docker 29.5.2; Compose 5.1.4; Docker-reported memory limit 7.682 GiB.
- Java 21.0.13.1 (host Microsoft OpenJDK; release Eclipse Temurin 21 image), Spring Boot 4.1.3, PostgreSQL 17.12, Node 26.13.1 benchmark client; Node 22.16.0 build image.
- Local release stack; model disabled; synthetic data. No remote deployment load tests.
- Post-test `docker stats` snapshot: application 573.3 MiB, release PostgreSQL 114.6 MiB. This is not peak memory or a measured minimum requirement. A separate development database was also running.

## Synchronous batch verification

Commands (healthy local release on port 8080):

```sh
node tests/benchmark.mjs 1000 benchmark-v2-1000.json
node tests/benchmark.mjs 100000 benchmark-v2-100000.json
```

One sequential HTTP client, batch size 100, standard policy, fresh call IDs, 100 warm-up calls excluded, no retries. Latency measures whole HTTP batches, not individual calls.

| Metric | 1,000 calls | 100,000 calls |
|---|---:|---:|
| Completed | 1,000 | 100,000 |
| Events | 9,711 | 971,423 |
| Elapsed (s) | 0.906 | 59.903 |
| Calls/s | 1,103.42 | 1,669.37 |
| Batch p50 (ms) | 78.671 | 56.974 |
| Batch p95 (ms) | 123.152 | 78.102 |
| Batch p99 (ms) | 123.152 | 92.966 |
| Errors / mismatches | 0 / 0 | 0 / 0 |
| PASS / REVIEW / VIOLATION | 286 / 143 / 571 | 28,572 / 14,286 / 57,142 |

See root `benchmark-v2-1000.json` and `benchmark-v2-100000.json` for raw outputs. Earlier `benchmark-1000.json` and `benchmark-100000.json` are historical baseline runs, not current-release measurements. The original 100,000-call run was 805.33 calls/s; the observed new rate is 2.07x higher, but different execution configurations prevent causal attribution. Synthetic verdict agreement is not real transcript accuracy.

## Durable ingestion

`node tests/ingestion-check.mjs 200` was run six times consecutively, eight submitting clients per invocation. Raw reported timings are recorded in `tests/ingestion-benchmark-v2.json`.

| Round | Accepted (ms) | Verified completion (ms) | Errors / mismatches |
|---|---:|---:|---:|
| 1 | 842 | 5884 | 0 / 0 |
| 2 | 607 | 5356 | 0 / 0 |
| 3 | 547 | 5652 | 0 / 0 |
| 4 | 674 | 5307 | 0 / 0 |
| 5 | 551 | 5450 | 0 / 0 |
| 6 | 563 | 5400 | 0 / 0 |

All 1,200 jobs reached verified completion. Summed round duration 33.049 s (36.31 calls/s, excluding between-round overhead). Individual round rates ranged from 33.99 to 37.69 calls/s. This is separate from the synchronous 100,000-call benchmark; no 100,000-call durable-queue run or continuous 24-hour run was performed. At 100,000/day the average is 1.157 calls/s, at 1,000,000/day 11.574 calls/s. Burst handling and sustained performance require further validation.

Restart recovery (phase 17): worker disabled, a synthetic unauthorized disclosure was submitted and returned PENDING with zero attempts. The app container was stopped and the normal worker-enabled container restarted using the same release database. The job returned COMPLETED with one attempt and a persisted VIOLATION, UNAUTHORIZED_DISCLOSURE at sequence 2. This tested queued-job survival, not a crash during a transaction.

## Tests and transcript screening

62 JUnit tests, zero failures, errors or skips; 9,500 seeded generated invariant scenarios. Eight release smoke checks passed. See `tests/transcript-quality-report.md` for 48 authored development examples (22 TP, 3 FP, 2 FN, 21 TN). Precision 88%, recall 91.67%, F1 89.8%; no independent holdout or real call dataset. Transcript results are not certified safe by absence of risk indicators.

## Reproducible execution

After stopping the release stack (retaining volume), `run-evaluation.cmd --rebuild` completed in 71.6666641 seconds, exit 0, with eight smoke checks. Docker rebuilt application layers, including npm installation and Maven packaging; base images were already present. This meets the 180-second target under those conditions. Fully cold image downloads and first-time initialization on a fresh host were not timed. The full JUnit suite was executed separately, not inside the packaging step. The last local npm audit reported zero known vulnerabilities.

## 10x considerations

Database admission and write contention, polling frequency, index/retention costs and bounded backlog are likely constraints; the actual 10x production bottleneck has not been isolated by profiling. Use sustained-arrival benchmarks and monitor queue depth/age, pool waits, write latency and CPU/heap. Partition pending work and scale workers, retain idempotency and transaction semantics, archive completed jobs and introduce authentication and trusted instrumentation before production use.
