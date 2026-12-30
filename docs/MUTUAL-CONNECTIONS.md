# Mutual connection preview

## Purpose

The mutual-connection preview answers a specific Syirkah Preneur networking question:

> Which Parties currently have an accepted Social Graph connection with both the authenticated viewer and the profile being viewed?

This is not a follower intersection. FOLLOW edges are directed and independent from bilateral connection requests. Only connections whose current lifecycle state is `ACTIVE` are included.

## Contract

`SocialGraphRelationshipQueryPort.findMutualConnections(tenant, first, second, limit)` returns at most 50 results.

- Both endpoints are canonical Ecosystem `PartyId` values.
- Tenant scope is mandatory in both connection lookups.
- Only `ACTIVE` connections participate. Pending, rejected, cancelled and removed requests do not.
- The result is a bounded preview, not an export or unbounded traversal API.
- Results are ordered by the later of the two connection acceptance timestamps, descending, then Party ID ascending for deterministic ties.
- The timestamp represents when the second of the two active connections was established.
- The query does not expose connection IDs, profile data, contact details or hidden relationship metadata.
- The first implementation does not provide pagination or a total count. A preview is sufficient for the first Preneur workflow and avoids introducing a cursor contract before a real paginated use case exists.

## Privacy and authorization

The authenticated viewer is resolved by `SocialGraphRelationshipReadFacade` from trusted tenant and identity context. A caller cannot supply its own viewer Party ID.

Before querying, the application requires the host's explicit `canViewRelationshipContext` decision for the target profile and rejects a blocked viewer/target pair. This decision defaults to **false**; hosts must explicitly implement relationship-context visibility. Profile visibility alone does not automatically reveal a person's connections.

Before returning the result, the application batch-checks visibility of every mutual Party from both the viewer and profile owner's perspectives. It filters Parties blocked with either endpoint in either direction. Missing visibility decisions are treated as hidden. No PII is returned.

Mute does not remove a Party from a mutual-connection preview; mute is a viewer-owned content-delivery preference, not a relationship-existence or profile-visibility rule.

## Persistence

The PostgreSQL adapter intersects two tenant-scoped sets of active bilateral connections. It does not infer connections from follows. The query is parameterized, bounded by the requested limit, and runs on Mutiny's worker pool.

Any future backend must implement the same contract and pass the same behavior tests. A Neo4j implementation must preserve tenant-qualified matching, active-state semantics, deterministic ordering and the application privacy boundary.
