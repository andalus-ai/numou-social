# Numou Social Graph

Reusable social-relationship capability for Numou. Social Graph stores tenant-scoped relationships between canonical Ecosystem `PartyId` references; it does not create duplicate Person or Organization master records.

## Repository status

- **M1 implemented:** bilateral connection lifecycle and trusted Party resolution.
- **M2 implemented:** directed FOLLOW, BLOCK and MUTE relationships with tenant-scoped idempotency, audit and transactional outbox.
- **M3 implemented:** privacy-aware relationship reads, block-aware filtering, bounded keyset pagination and signed cursors.
- **M4 integration:** the optional host adapter lives in `andalus-ai/numou-security`. This repository has a cross-repository compatibility workflow for the Security adapter.
- **M5 delivery foundation:** PostgreSQL-backed leased outbox claims, aggregate ordering, lease fencing, bounded retry/dead-letter state, publisher-neutral sequential dispatch, and tenant-scoped audited dead-letter redrive. Delivery is at-least-once; consumers must be idempotent.
- **M6 networking query:** a bounded mutual-connection preview over ACTIVE bilateral connections, with explicit relationship-context visibility, symmetric block filtering and PostgreSQL integration tests.
- **Optional Quarkus runtime:** `social-graph-runtime-quarkus` provides opt-in scheduled outbox dispatch. Scheduling defaults to off; the application core remains runtime-neutral.
- **Current persistence profile:** PostgreSQL/JDBC is the implemented and supported baseline for the first Syirkah Preneur rollout.
- **Neo4j direction:** a first-class authoritative Neo4j backend is being evaluated through [ADR-001](docs/adr/ADR-001-neo4j-primary-social-graph.md). It is not implemented or production-ready. Any future deployment selects exactly one authoritative backend; dual writes are prohibited.

The source was recovered from the historical `andalus-ai/numu` Social Graph implementation at commit `173002fcf95e3f314c38efb02caeefb0c0fdc6c8` (M1 Ecosystem identity adapter integration). See [source recovery record](docs/SOURCE-RECOVERY.md).

## Module layout

```text
social-graph-domain/           # connection and directed relationship aggregates
social-graph-spi/              # transaction, policy, query, audit, idempotency and outbox contracts
social-graph-application/      # commands, authorization, Party resolution and privacy-aware reads
social-graph-runtime-quarkus/  # optional Quarkus scheduler integration
social-graph-persistence-jdbc/ # PostgreSQL unit of work, migrations and adapter tests
```

## First product scope

The first consumer is Syirkah Preneur. The initial networking foundation covers:

- Tenant-scoped bilateral connection lifecycle: request, accept, reject, cancel and remove.
- Directed FOLLOW, BLOCK and MUTE edges with explicit inverse commands.
- Fail-closed command authorization and profile-visibility policy.
- Symmetric block enforcement and directional mute semantics.
- Tenant-scoped idempotency, optimistic version checks, append-only audit history and transactional outbox intent.
- Privacy-aware following/follower reads with keyset pagination and signed cursors.
- Bounded mutual-connection preview over ACTIVE bilateral connections, with relationship-context visibility explicitly opted in by the host; see [Mutual connection preview](docs/MUTUAL-CONNECTIONS.md).

Social Graph does not own Party profiles, identity credentials, organization membership, employment, commercial partnerships, content, feed ranking, messaging, or opportunity/deal lifecycles. These remain in their owning Numou capabilities and are composed through public contracts.

## Security boundary

A host must authenticate requests and derive tenant, issuer and subject only from verified security context. Never accept them from request bodies, headers or query parameters as caller-controlled identity. The host must provide a fail-closed `SocialGraphAuthorizationPort` that verifies tenant membership and action permission, plus authoritative profile visibility and an explicit relationship-context visibility provider. Mutual-connection previews remain hidden unless the host opts in through `canViewRelationshipContext`.

Do not equate `UserId`, `PersonRef`, `OrganizationId`, driver IDs or other domain identifiers with `PartyId` based on UUID equality. Use explicit Ecosystem associations.

See [Security integration contract](docs/SECURITY-INTEGRATION.md). The Security adapter remains owned by `numou-security`; this repository verifies cross-repository compatibility without introducing a reverse dependency.

## Build

This repository uses the Numou framework parent and Ecosystem artifacts. GitHub Actions bootstraps the required parent, Foundation and Ecosystem reactors from the pinned Numou Core source revision before verifying Social Graph.

Local reactor command after bootstrapping the same contracts:

```bash
mvn -B -ntp -f pom.xml -pl social-graph-persistence-jdbc,social-graph-runtime-quarkus -am verify
```

## Event delivery

See [Outbox delivery protocol](docs/OUTBOX-DELIVERY.md) for claim/lease semantics, retry policy, host composition and operational limitations. Social Graph does not depend on a broker or Notification; the host supplies `SocialGraphOutboxPublisher`.
