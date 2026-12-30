# ADR-001: Social Graph persistence and first production scope

- **Status:** Proposed — implementation decision pending adapter proof
- **Date:** 2026-12-30
- **Scope:** `numou-social/social-graph`
- **Decision owners:** Numou Social maintainers

## Context

The first consumer is Syirkah Preneur: a people-and-organization networking platform that needs dependable identity-linked relationships and privacy-aware relationship context. This is not a plan to reproduce Facebook or LinkedIn infrastructure.

The first product scope is deliberately bounded:

- connect requests with accept, reject, cancel and remove;
- directed follow/unfollow;
- block and mute with explicit, tested policy semantics;
- bounded follower/following lists;
- mutual connections and small, bounded relationship-context queries;
- tenant isolation, authorization, visibility filtering, idempotency, audit and reliable event publication.

Social Graph does not own Party profiles, identity credentials, organization membership, employment, commercial partnerships, content, messaging, feed ranking, or opportunity/deal lifecycles. Preneur composes those capabilities through public contracts. Content publishing belongs to `numou-content`; interactions, feed, community, discovery and moderation remain separate capabilities.

The current implementation has a PostgreSQL/JDBC adapter. Its unit of work executes a synchronous transaction callback on Mutiny's worker pool and includes graph aggregates, idempotency, audit and outbox writes on one physical database transaction. The JDBC outbox delivery, dead-letter, redrive and health adapters are also PostgreSQL-specific.

## Decision direction

1. **Keep the existing PostgreSQL profile as the supported baseline for the first Preneur rollout.** It is already implemented and provides the current transactional contract. Do not delay the initial networking capability on an unproven second persistence adapter.
2. **Design Social Graph SPI to permit a first-class Neo4j authoritative profile.** Neo4j is a real graph persistence option, not merely an analytics requirement. However, it is not declared production-ready or selected as the default until the adapter passes the parity gates below.
3. **A deployment selects exactly one authoritative graph persistence profile.** Never dual-write graph state to PostgreSQL and Neo4j. A rebuildable read projection is a separate, explicitly eventual-consistency design and is not part of this ADR.
4. **The selected backend owns the complete transaction boundary.** In a Neo4j profile, graph mutations, tenant-scoped idempotency, append-only audit and corresponding outbox intent must commit atomically in Neo4j. Neo4j must also provide its own outbox delivery, operations/redrive and health adapters; JDBC outbox stores cannot be paired with a Neo4j graph transaction.
5. **Keep domain and application layers storage-neutral.** No Neo4j driver types, Cypher, JDBC or vendor annotations may leak into domain or SPI.
6. **Do not add generic/unbounded graph traversal APIs.** Add only bounded query contracts justified by concrete Preneur workflows, initially mutual connections and relationship context. Existing follower/following reads remain keyset-paginated.
7. **Do not introduce Facebook-scale infrastructure in this phase.** No distributed graph sharding, ML ranking, large-scale feed fanout, global recommendation engine, or mandatory broker/cache/search cluster.

## Domain ownership and graph semantics

Social Graph owns only social relationships:

- `FOLLOWS`: directed; source follows target.
- `BLOCKS`: stored as a directed assertion, enforced symmetrically by policy.
- `MUTES`: directed and viewer-owned.
- `CONNECTED_TO`: bilateral connection lifecycle, represented by the existing connection aggregate and its requester/recipient roles.

A social follow is not employment, organization membership, supplier/customer status, a commercial partnership or a Syirkah contract. Those lifecycles remain authoritative in their owning Numou capabilities. Social Graph may consume carefully governed projections for discovery later, but must not become their source of truth.

Ecosystem `PartyId` remains the canonical person/organization reference. Social Graph stores references and relationship metadata only; it must not duplicate Party profiles or identity authority.

## Tenant and privacy model

The first deployment may use a shared database, but every persisted record and every query is tenant-qualified. Tenant identity comes only from trusted host security context. Tenant membership and action authorization are distinct checks.

For Neo4j, tenant scope must be carried through every node identity, edge identity, uniqueness constraint, mutation and traversal. Every path must constrain both endpoints and every traversed relationship to the same tenant. A graph path, Party ID, relationship ID or cursor is never authorization.

The application must apply fail-closed authorization, profile visibility/consent policy and symmetric block filtering before returning relationship data. Mute remains directional. Counts and mutual-connection results can reveal private relationships and therefore require explicit visibility policy; they are not automatically public.

The initial tenancy model is shared-database tenant partitioning. Per-tenant databases or dedicated large-tenant isolation are future deployment options, not assumptions in the first implementation. Any future partitioning design must preserve uniqueness, transaction boundaries and cross-tenant non-disclosure.

## Neo4j model: hypothesis to validate

A candidate model uses tenant-scoped Party nodes and a uniquely constrained relationship/edge aggregate node linked to source and target Party nodes. This can represent stable relationship identity, lifecycle/history and tenant-scoped uniqueness without assuming that arbitrary Neo4j relationship properties have relational unique constraints.

Bilateral connections remain a separate aggregate with requester/recipient roles and an open-pair uniqueness invariant. A pending request must not be represented as two independent follow edges.

This model is a design hypothesis, not a proven implementation. Before adopting it, build a small real-Neo4j prototype and test concurrent creation/removal, duplicate prevention, tenant-qualified traversal plans, index usage and realistic query latency. Compare it with direct typed relationships plus a separately constrained identity/guard node. Choose the simplest model that proves race-safe invariants and acceptable query plans.

All schema constraints and indexes must be versioned, repeatable migrations. Cypher must be parameterized. Queries must have explicit depth and result bounds; no unrestricted variable-length paths or unbounded result materialization.

## Transaction and runtime compatibility

The existing `SocialGraphUnitOfWork` has a synchronous callback (`Function<SocialGraphTransaction, T>`) wrapped in a Mutiny `Uni`. The JDBC adapter runs blocking work on a worker pool. A Neo4j implementation must respect this contract:

- use a synchronous Neo4j transaction inside a worker-thread execution path, or propose and separately review a genuinely asynchronous SPI redesign;
- never block an event-loop thread;
- keep one driver session/transaction scoped to one unit of work and close it deterministically;
- do not return lazy database-backed values beyond the transaction callback;
- retry only failures known to be safe to retry, and rerun the complete idempotent transaction where required;
- prove aggregate mutation, idempotency, audit and outbox atomicity with rollback tests.

Do not force the current JDBC outbox delivery implementation onto Neo4j. A Neo4j profile needs bounded concurrent claims, lease/fencing semantics, aggregate ordering, retries, dead-lettering, audited redrive and payload-free health with behavior equivalent to the supported contract. Delivery remains at-least-once; consumers deduplicate by event ID.

## First release architecture

The initial product path is:

1. Ecosystem identity resolution supplies the canonical Party reference.
2. Security supplies verified tenant/actor context and fail-closed authorization.
3. Social Graph handles connection/follow/block/mute commands and privacy-aware relationship reads.
4. Social Graph emits versioned outbox events atomically with state changes.
5. Preneur consumes public Social Graph contracts/events to support networking, introductions and opportunity context.
6. Content and other social capabilities remain independently owned and integrate through public contracts.

PostgreSQL is the first rollout profile. Neo4j can replace it as the authoritative graph backend only after it passes the parity gates; the application must not change behavior based on which backend is selected.

## Neo4j acceptance gates

A Neo4j adapter is not complete when it merely compiles or can read a graph. Before a production profile is enabled, CI must use a real Neo4j container and verify:

- all existing connection and relationship lifecycle behavior;
- tenant isolation for reads, writes, idempotency and every traversal;
- race-safe uniqueness under concurrent duplicate commands;
- optimistic concurrency and deterministic conflict handling;
- atomic commit and rollback of graph state, idempotency, audit and outbox;
- parity for bounded follower/following and policy queries;
- bounded mutual-connection queries with privacy/block filtering;
- outbox claim leases, fencing, ordering, retries, dead-letter and audited redrive across concurrent workers;
- schema migration from an empty database and from the previous schema version;
- driver pool limits, transaction timeouts, shutdown and failure recovery;
- load tests with realistic degree distributions, including high-degree Parties.

The deployment must fail fast if both JDBC and Neo4j authoritative adapters are activated together. Backup/restore and disaster-recovery procedures must be documented and exercised before production.

## Implementation sequence

1. Keep the current PostgreSQL networking capability stable and use it for the first Preneur integration.
2. Add contract-level tests that define backend-independent behavior for relationship lifecycle, policies, queries and outbox semantics.
3. Prototype and benchmark the candidate Neo4j model against the first real Preneur query set.
4. Implement the Neo4j persistence adapter only after the model and transaction compatibility are proven.
5. Implement Neo4j-native outbox delivery/operations/health and run the complete acceptance suite.
6. Enable Neo4j as an explicit deployment profile; retain PostgreSQL as an alternative. Never dual-write.
7. Add further graph queries only when a concrete Preneur/social-network use case requires them and privacy policy is defined.

## Consequences

This approach gives Preneur a practical networking foundation now, preserves the option to use Neo4j as the actual authoritative graph engine, and avoids prematurely committing the product to an unverified data model or a distributed architecture it does not yet need. It also makes the cost of a Neo4j profile explicit: full transactional and operational parity, not just graph-shaped storage.
