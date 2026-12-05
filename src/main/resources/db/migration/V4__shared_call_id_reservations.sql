LOCK TABLE audit_records, ingestion_jobs IN SHARE ROW EXCLUSIVE MODE;

CREATE TABLE call_id_reservations (
    call_id VARCHAR(128) PRIMARY KEY,
    request_hash VARCHAR(64) NOT NULL
);

-- Published results remain immutable when a legacy queue row used a different payload.
INSERT INTO call_id_reservations (call_id, request_hash)
SELECT call_id, request_hash FROM audit_records;

INSERT INTO call_id_reservations (call_id, request_hash)
SELECT call_id, request_hash FROM ingestion_jobs
ON CONFLICT (call_id) DO NOTHING;

-- Preserve historical job records and resolve pending legacy conflicts without reprocessing.
UPDATE ingestion_jobs AS job
SET state = 'FAILED', events = NULL, error_code = 'CALL_ID_CONFLICT', updated_at = CURRENT_TIMESTAMP
FROM call_id_reservations AS reservation
WHERE job.call_id = reservation.call_id
  AND job.request_hash <> reservation.request_hash
  AND job.state = 'PENDING';
