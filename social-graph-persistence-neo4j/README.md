# Neo4j model proof (not a persistence adapter)

This module is deliberately a test-only architecture proof. It is not wired into
Quarkus CDI, does not implement `SocialGraphUnitOfWork`, and must not be selected
as an authoritative persistence profile.

## What the proof currently validates

Against a real Neo4j 5.26 container, the integration tests verify:

- composite uniqueness for Party identity within a tenant;
- composite uniqueness for relationship aggregate identity within a tenant;
- identical Party and relationship identifiers can exist in different tenants;\n- concurrent forward and reverse connection requests, after canonical endpoint ordering, converge on one tenant-scoped `SocialConnectionPair` node under a composite uniqueness constraint;\n- a narrowly scoped compare-and-set proof serializes competing `PENDING` → `ACTIVE` and `PENDING` → `CANCELLED` transitions on one connection request, allowing exactly one winner for expected version 0 and incrementing the version once;
- a traversal is tenant-qualified at the source Party, relationship aggregate,
  and target Party, preventing a cross-tenant path from being returned.

The candidate graph representation uses tenant-scoped `SocialParty` nodes and
`SocialRelationshipIdentity` aggregate nodes connected by explicit
`SOCIAL_RELATIONSHIP` and `TARGETS` edges. This is one model candidate, not a
final schema decision.

## Explicitly not proven

This proof does not establish:

- a complete active relationship lifecycle (pending/accepted/removed), endpoint authorization, or idempotent command semantics;\n- full domain lifecycle parity: the concurrency proof covers only one `PENDING` accept-vs-cancel race, not every transition, actor authorization, retries, or stale-write handling across the complete command path;
- transactional parity for domain aggregates, idempotency, audit and outbox;
- optimistic concurrency or retry behavior;
- graph query parity for FOLLOW, BLOCK, MUTE, connection lifecycle, follower /
  following pagination, or mutual connections;
- Neo4j outbox claiming, leases, fencing, retries, dead-lettering, redrive or
  health operations;
- performance, index plans, pool sizing, backup/restore or failover behavior.

Do not add a production CDI adapter or enable a Neo4j deployment profile based
only on these tests. Those capabilities must be implemented and validated
against the acceptance gates in
[ADR-001](../docs/adr/ADR-001-neo4j-primary-social-graph.md).

PostgreSQL/JDBC remains the only supported persistence implementation. A
deployment must use one authoritative backend; dual writes are prohibited.
