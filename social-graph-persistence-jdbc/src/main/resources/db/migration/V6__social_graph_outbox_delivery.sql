ALTER TABLE sg_outbox
    ADD COLUMN last_error VARCHAR(2000);

-- The aggregate-version prefix makes the ordering predicate efficient while
-- retaining the existing due-work index for dispatcher polling.
CREATE INDEX ix_sg_outbox_aggregate_delivery_order
    ON sg_outbox (tenant_id, aggregate_type, aggregate_id, aggregate_version, created_at, event_id)
    WHERE published_at IS NULL;

ALTER TABLE sg_outbox
    ADD CONSTRAINT ck_sg_outbox_lease_pair
    CHECK ((lease_token IS NULL) = (leased_until IS NULL));

ALTER TABLE sg_outbox
    ADD CONSTRAINT ck_sg_outbox_terminal_state
    CHECK (published_at IS NULL OR dead_lettered_at IS NULL);
