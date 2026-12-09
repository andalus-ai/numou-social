-- Directed relationship state is independent of bilateral connection requests.
CREATE TABLE sg_relationship (
 tenant_id UUID NOT NULL, relationship_id UUID NOT NULL, source_party_id UUID NOT NULL, target_party_id UUID NOT NULL,
 following BOOLEAN NOT NULL DEFAULT FALSE, blocked BOOLEAN NOT NULL DEFAULT FALSE, muted BOOLEAN NOT NULL DEFAULT FALSE,
 created_at TIMESTAMPTZ NOT NULL, updated_at TIMESTAMPTZ NOT NULL, version INTEGER NOT NULL CHECK (version >= 0),
 PRIMARY KEY (tenant_id, relationship_id), CONSTRAINT ux_sg_relationship_directed_edge UNIQUE (tenant_id, source_party_id, target_party_id),
 CHECK (source_party_id <> target_party_id), CHECK (updated_at >= created_at)
);
CREATE INDEX ix_sg_relationship_incoming ON sg_relationship (tenant_id,target_party_id,source_party_id) WHERE following=TRUE AND blocked=FALSE;
CREATE INDEX ix_sg_relationship_outgoing ON sg_relationship (tenant_id,source_party_id,target_party_id) WHERE following=TRUE AND blocked=FALSE;
CREATE INDEX ix_sg_relationship_block_reverse ON sg_relationship (tenant_id,target_party_id,source_party_id) WHERE blocked=TRUE;
CREATE TABLE sg_relationship_command_idempotency (
 tenant_id UUID NOT NULL,idempotency_key VARCHAR(128) NOT NULL,command_fingerprint VARCHAR(256) NOT NULL,relationship_id UUID NOT NULL,created_at TIMESTAMPTZ NOT NULL,
 PRIMARY KEY (tenant_id,idempotency_key), FOREIGN KEY (tenant_id,relationship_id) REFERENCES sg_relationship(tenant_id,relationship_id)
);
CREATE TABLE sg_relationship_audit (
 audit_id UUID PRIMARY KEY,tenant_id UUID NOT NULL,relationship_id UUID NOT NULL,actor_party_id UUID NOT NULL,action VARCHAR(32) NOT NULL,
 following BOOLEAN NOT NULL,blocked BOOLEAN NOT NULL,muted BOOLEAN NOT NULL,idempotency_key VARCHAR(128) NOT NULL,occurred_at TIMESTAMPTZ NOT NULL,
 FOREIGN KEY (tenant_id,relationship_id) REFERENCES sg_relationship(tenant_id,relationship_id)
);
CREATE INDEX ix_sg_relationship_audit_history ON sg_relationship_audit(tenant_id,relationship_id,occurred_at,audit_id);
CREATE FUNCTION sg_reject_relationship_audit_mutation() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN RAISE EXCEPTION 'social graph relationship audit is append-only'; END; $$;
CREATE TRIGGER trg_sg_relationship_audit_immutable BEFORE UPDATE OR DELETE ON sg_relationship_audit FOR EACH ROW EXECUTE FUNCTION sg_reject_relationship_audit_mutation();
-- Relationship events reuse sg_outbox; its aggregate_id is intentionally UUID and supports both aggregate types.
