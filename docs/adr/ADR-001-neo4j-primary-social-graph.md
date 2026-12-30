# ADR-001: Neo4j as a first-class Social Graph persistence backend

- **Status:** Accepted for implementation
- **Date:** 2026-12-30
- **Scope:** `numou-social/social-graph`
- **Decision owners:** Numou Social maintainers

## Context

Social Graph is a first-class capability of Numou Social. Its core workload is a continuously evolving graph of canonical Ecosystem Parties and their relationships: bilateral connection requests, directed follows, blocks and mutes. The graph is not merely an analytics projection. Product features need bounded relationship traversals, mutual-connection discovery and multi-hop queries as normal application workloads.

The current implementation provides a PostgreSQL/JDBC persistence adapter. Its transaction boundary intentionally includes graph aggregates, idempotency records, audit records and outbox events. The outbox dispatcher additionally has JDBC delivery, dead-letter, redrive and health adapters.

A Neo4j implementation must not be added as a second independently writable copy of the graph. Doing so would create dual-write consistency gaps and leave it unclear which database answers authoritative social relationship queries.

## Decision

1. **Neo4j is a first-class, authoritative persistence backend for Social Graph in a Neo4j deployment profile.** It stores the Social Graph aggregates and serves the application's relationship query and policy ports. Graph traversal is a normal read path, not a best-effort projection.
2. **PostgreSQL/JDBC remains a fully supported alternative persistence profile.** A deployment selects one graph persistence profile. The application must not dual-write graph aggregates to both backends.
3. **The selected backend owns the complete Social Graph transaction boundary.** In the Neo4j profile, graph aggregate changes, tenant-scoped idempotency, append-only audit and the corresponding outbox event must commit in one Neo4j transaction. The Neo4j profile must also provide its own outbox delivery, dead-letter/redrive and health adapters; it must not reuse JDBC outbox stores against a different database.
4. **The domain and application layers remain storage-neutral.** Existing SPI ports are the contract. New graph traversal ports may be introduced only for product queries that cannot be expressed safely and efficiently through existing bounded query ports.
5. **Canonical identity remains in Ecosystem.** Neo4j stores Party IDs and tenant-scoped graph references, not duplicate Party profiles or identity authority.
6. **Tenant isolation is mandatory in every node key, relationship/edge key, uniqueness constraint and Cypher query.** A traversal must carry the tenant predicate throughout the path. No cross-tenant graph traversal is permitted.
7. **Authorization and relationship policy remain application responsibilities.** Neo4j query results do not grant access. Block semantics remain symmetric at enforcement time; mute remains directional. The application continues to apply visibility and authorization policy before returning data.
8. **Neo4j is optional at the product/deployment level.** The default PostgreSQL deployment must not require Neo4j, and the domain/application modules must not depend on the Neo4j driver.

## Graph model

Use tenant-scoped Party nodes keyed by `(tenantId, partyId)`. Keep canonical Party data outside this module.

Represent directed relationship edges with a stable edge identity and typed semantics (`FOLLOWS`, `BLOCKS`, `MUTES`). Because Neo4j does not provide relational-style uniqueness constraints on arbitrary relationship properties, enforce relationship identity and active-edge uniqueness through a uniquely constrained tenant-scoped edge node (or an equivalently race-safe model) connected to its source and target Party nodes. This also preserves removed relationship history and metadata without relying on unsafe `MERGE` assumptions.

Represent bilateral connection requests as a tenant-scoped `SocialConnection` aggregate with participant links. Preserve requester/recipient roles, state transitions, optimistic versioning and the open-pair uniqueness invariant. Do not model a pending request as two independent FOLLOW edges.

Required constraints and indexes must be created by versioned, idempotent Neo4j schema migrations. All graph lookups and mutations must include tenant scope, including relationship IDs and connection IDs.

## Transaction and outbox model

The Neo4j adapter must implement the existing `SocialGraphUnitOfWork` and `SocialGraphTransaction` contracts. It must atomically persist:
- relationship and connection aggregate mutations;
- idempotency fingerprints and command results;
- append-only audit records;
- outbox events emitted by the same command.

The Neo4j deployment profile must implement the existing outbox delivery and operations ports against the same Neo4j database. Claiming must be bounded and concurrency-safe across service instances, with lease tokens/fencing, retry scheduling, dead-lettering and audited redrive. Delivery remains at-least-once; consumers deduplicate by event ID. The existing JDBC delivery and operations adapters remain paired with the JDBC persistence profile only.

## Query model

The Neo4j adapter must implement existing bounded relationship queries and policy lookups. It may add graph traversal query ports for:
- mutual connections;
- bounded paths with a caller-specified maximum depth;
- privacy-aware discovery candidates;
- shared-neighbor and relationship-context queries.

Every traversal must:
- require tenant ID and bounded depth/result limits;
- return stable keyset pagination or an explicitly bounded page contract;
- exclude blocked pairs according to application policy;
- avoid unbounded `[*]` path patterns and unbounded result materialization;
- return Party IDs and relationship metadata, not copied Party profile data.

## Operational and security requirements

- Use the official Neo4j Java driver behind the persistence module; do not leak driver types into SPI/domain.
- Keep driver sessions/transactions scoped to one unit of work and close them deterministically.
- Run blocking driver operations on a worker executor if the synchronous driver is used; never block an event loop.
- Use parameterized Cypher exclusively.
- Define connection pool, transaction timeout, retry and shutdown behavior in the optional runtime integration.
- Expose payload-free operational health and metrics with bounded cardinality.
- Provide a full rebuild/export path only as an explicit migration/maintenance operation, not as a normal dual-write mechanism.
- Integration tests must use a real Neo4j container and cover tenant isolation, concurrent active-edge uniqueness, optimistic conflicts, idempotency, atomic audit/outbox writes, policy semantics and bounded traversals.

## Consequences

### Positive
- The social network's graph is stored and queried natively.
- Multi-hop and mutual-relationship workloads have a natural execution model.
- The existing PostgreSQL deployment remains available for smaller or simpler installations.
- No cross-database dual-write consistency problem is introduced.

### Trade-offs
- Neo4j deployments operate a graph database and need graph-specific backup, restore, migration and capacity practices.
- The Neo4j adapter must reproduce the complete transactional guarantees of the current JDBC adapter; a read-only projection is not sufficient.
- Outbox delivery/operations need a backend-specific implementation to preserve the single-database transaction boundary.

## Implementation sequence

1. Add an optional `social-graph-persistence-neo4j` module and versioned graph schema constraints.
2. Implement `SocialGraphUnitOfWork` / `SocialGraphTransaction` and existing relationship query/policy ports.
3. Implement Neo4j-backed outbox delivery, operations, dead-letter redrive and health ports in the same module.
4. Add Testcontainers integration coverage for Neo4j, including multi-instance lease and concurrency cases.
5. Add explicit deployment profile selection and documentation; fail fast if both JDBC and Neo4j adapters are accidentally activated as competing beans.
6. Add only the bounded graph traversal APIs required by Social Discovery / Preneur use cases.

The Neo4j adapter is complete only when steps 1-5 pass CI. A module skeleton or a read-only graph projection does not satisfy this ADR.
