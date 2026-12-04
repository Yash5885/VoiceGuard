
CREATE EXTENSION IF NOT EXISTS vector;

CREATE TABLE audit_records (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    call_id VARCHAR(128) NOT NULL UNIQUE,
    request_hash VARCHAR(64) NOT NULL,
    scope VARCHAR(50) NOT NULL,
    verdict VARCHAR(20) NOT NULL,
    policy_version VARCHAR(50) NOT NULL,
    findings JSONB NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT valid_verdict
        CHECK (verdict IN ('PASS', 'REVIEW', 'VIOLATION'))
);

CREATE INDEX idx_audit_records_verdict
    ON audit_records (verdict);

CREATE INDEX idx_audit_records_created_at
    ON audit_records (created_at DESC);
