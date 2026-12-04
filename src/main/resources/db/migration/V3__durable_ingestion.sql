CREATE TABLE ingestion_jobs (
    call_id VARCHAR(128) PRIMARY KEY,
    request_hash VARCHAR(64) NOT NULL,
    events JSONB,
    state VARCHAR(16) NOT NULL DEFAULT 'PENDING' CHECK (state IN ('PENDING','COMPLETED','FAILED')),
    attempts INTEGER NOT NULL DEFAULT 0 CHECK (attempts >= 0),
    error_code VARCHAR(64),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    available_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CHECK ((state = 'PENDING' AND events IS NOT NULL) OR (state <> 'PENDING' AND events IS NULL))
);
CREATE INDEX idx_ingestion_pending ON ingestion_jobs (available_at, created_at, call_id) WHERE state = 'PENDING';
