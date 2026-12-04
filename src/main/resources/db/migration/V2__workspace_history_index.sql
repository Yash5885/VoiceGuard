CREATE INDEX idx_audit_records_call_id_prefix ON audit_records (call_id varchar_pattern_ops);
