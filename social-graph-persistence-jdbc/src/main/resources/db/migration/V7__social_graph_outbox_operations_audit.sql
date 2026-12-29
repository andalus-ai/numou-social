CREATE TABLE sg_outbox_operation_audit (
    operation_id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL,
    event_id UUID NOT NULL REFERENCES sg_outbox (event_id),
    action VARCHAR(24) NOT NULL CHECK (action IN ('REDRIVE')),
    operator_subject VARCHAR(256) NOT NULL,
    reason VARCHAR(1000) NOT NULL,
    previous_attempts INTEGER NOT NULL CHECK (previous_attempts >= 1),
    previous_error VARCHAR(2000),
    occurred_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX ix_sg_outbox_operation_audit_history
    ON sg_outbox_operation_audit (tenant_id, event_id, occurred_at, operation_id);

CREATE FUNCTION sg_reject_outbox_operation_audit_mutation()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION 'social graph outbox operation audit is append-only';
END;
$$;

CREATE TRIGGER trg_sg_outbox_operation_audit_immutable
    BEFORE UPDATE OR DELETE ON sg_outbox_operation_audit
    FOR EACH ROW EXECUTE FUNCTION sg_reject_outbox_operation_audit_mutation();
