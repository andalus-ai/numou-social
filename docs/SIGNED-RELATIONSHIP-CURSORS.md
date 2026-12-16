# Signed relationship-list cursors

Relationship-list cursors are opaque, versioned HMAC-SHA-256 tokens. The JDBC adapter
validates the MAC before trusting the payload, then binds the cursor to its tenant,
list owner, and direction. A cursor is a pagination position, not an authorization
grant; tenant, profile visibility, consent, and block policy checks still run on every page.

## Key-ring configuration

Configure an active key ID and a semicolon-separated key ring. Each key is an unpadded
Base64 URL-encoded random secret with at least 32 bytes (256 bits):

```properties
numou.social-graph.cursor.hmac.active-key-id=2026-12
numou.social-graph.cursor.hmac.key-ring=2026-11=<base64url-old-key>;2026-12=<base64url-new-key>
```

The active key must be present in the ring. All replicas serving the same environment
must receive identical active-key and key-ring configuration from the secret manager.
The codec never generates key material. Do not commit secrets, derive them from tenant
identifiers, or generate per-process values.

## Zero-downtime rotation

1. Generate a new random key with at least 256 bits of entropy and assign a new key ID.
2. Deploy the new key to every replica as a verification key while retaining the old key;
   keep the old key active during this preparation rollout.
3. After every replica has both keys, change the active key ID to the new key across the
   fleet. New cursors now carry the new key ID; old cursors remain verifiable.
4. Retain the old key for at least the maximum cursor lifetime plus deployment/rollback
   margin. Then remove it from every replica's ring.
5. Keep a removed key in a secure rollback escrow only according to the organization's
   key-retention policy; never re-enable it without an explicit incident/rotation decision.

The rollout must be coordinated: a replica cannot verify a cursor signed with a key it
does not have. Configuration should be atomically deployed and monitored across replicas.
The cursor format is version 2 and includes the key ID inside the authenticated payload.

## Version 1 migration

The previous single-secret cursor format (version 1) can be accepted temporarily by
setting `numou.social-graph.cursor.hmac.legacy-secret` to the exact old UTF-8 secret.
The property is optional. Remove it after all v1 cursors have expired or clients have
restarted pagination. Version 1 cursors are never issued by this codec.

## Security and operations

Tokens are limited to 2,048 characters and use canonical unpadded Base64 URL encoding.
MAC comparison uses the JDK constant-time comparison primitive. Unknown key IDs,
malformed, altered, cross-tenant, cross-owner, and cross-direction tokens are rejected
with the same public error. Keep cursor values out of logs and analytics. Apply normal
API rate limits and bounded page sizes.
