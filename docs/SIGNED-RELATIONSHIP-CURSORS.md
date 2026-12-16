# Signed relationship-list cursors

Relationship-list cursors are opaque, versioned tokens authenticated with HMAC-SHA-256.
The JDBC adapter validates the MAC before parsing the payload and then binds the cursor
to its tenant, list owner, and direction. A cursor is a pagination position, not an
authorization grant; normal visibility and block checks still run on every page.

## Host configuration

Every Social Graph replica in the same environment must receive the same stable secret
through its secret manager:

```properties
numou.social-graph.cursor.hmac-secret=<at-least-32-random-UTF-8-bytes>
```

Do not commit the value, place it in source control, derive it from a tenant identifier,
or generate a new random value at process startup. Missing or short configuration fails
application startup rather than silently issuing unsigned cursors. Use a cryptographically
random secret with at least 256 bits of entropy.

## Rotation and compatibility

The current codec uses cursor format version 1 and one active key. Rotating the secret
invalidates cursors issued with the previous secret; clients should restart pagination
when they receive an invalid-cursor response. Coordinate rotation across replicas so
they never serve different active keys concurrently. A future key-ring/key-id contract
can support overlapping rotation without weakening verification.

Tokens are bounded to 2,048 characters and use canonical unpadded Base64 URL encoding.
MAC comparison uses the JDK constant-time comparison primitive. Malformed, altered,
cross-tenant, cross-owner, and cross-direction tokens are rejected uniformly.

## Operational notes

Keep cursor values out of application logs and analytics because they are opaque
continuation tokens. Apply ordinary request rate limits and page-size limits at the
host API. Cursor validity does not replace tenant authorization, profile visibility,
consent, or block policy checks.
