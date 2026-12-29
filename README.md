# Numou Social Graph

Reusable social-relationship capability for Numou. Social Graph stores tenant-scoped relationships between canonical Ecosystem `PartyId` references; it does not create duplicate Person or Organization master records.

## Repository status

- **M1 implemented:** bilateral connection lifecycle and trusted Party resolution.
- **M2 implemented:** directed FOLLOW, BLOCK and MUTE relationships with tenant-scoped idempotency, audit and transactional outbox.
- **M3 implemented:** privacy-aware relationship reads, block-aware filtering, bounded keyset pagination and signed cursors.
- **M4 integration:** the optional host adapter lives in `andalus-ai/numou-security`. This repository now has a cross-repository compatibility workflow that builds the Security adapter against the Social Graph revision under test.
- **M5 delivery foundation:** PostgreSQL-backed leased outbox claims, aggregate ordering, lease fencing, bounded retry/dead-letter state, publisher-neutral sequential dispatch, and tenant-scoped audited dead-letter redrive are implemented. The delivery guarantee is at-least-once; consumers must be idempotent. A transport-neutral metrics port is available; an optional Quarkus adapter provides scheduled dispatch.
- **Optional Quarkus runtime:** `social-graph-runtime-quarkus` provides an opt-in scheduled outbox dispatcher. Scheduling defaults to off and is enabled by host configuration; the application core remains runtime-neutral.
- **Authoritative persistence:** PostgreSQL. Neo4j is not required and must remain an optional, rebuildable projection if introduced later.

The source was recovered from the historical `andalus-ai/numu` Social Graph implementation at commit `173002fcf95e3f314c38efb02caeefb0c0fdc6c8` (M1 Ecosystem identity adapter integration). See [source recovery record](docs/SOURCE-RECOVERY.md).

## Module layout

```text
social-graph-domain/           # connection and directed relationship aggregates
social-graph-spi/              # transaction, policy, query, audit, idempotency and outbox contracts
social-graph-application/      # commands, authorization, Party resolution and privacy-aware reads
social-graph-runtime-quarkus/  # optional Quarkus scheduler integration
social-graph-persistence-jdbc/ # PostgreSQL unit of work, migrations and adapter tests
```

## Capability behavior

- Tenant-scoped bilateral connection lifecycle: request, accept, reject, cancel and remove.
- Directed FOLLOW, BLOCK and MUTE edges with explicit inverse commands.
- Canonical Ecosystem Party references and tenant-scoped issuer/subject-to-Party association; identity linkage is not tenant membership or authorization.
- Fail-closed command authorization and profile-visibility policy.
- Symmetric block enforcement and directional mute semantics.
- Tenant-scoped idempotency, optimistic version checks, append-only audit history and transactional outbox intent.
- Privacy-aware following/follower reads with keyset pagination and signed cursors.

## Security boundary

A host must authenticate requests and derive tenant, issuer and subject only from verified security context. Never accept them from request bodies, headers or query parameters as caller-controlled identity. The host must provide a fail-closed `SocialGraphAuthorizationPort` that verifies tenant membership and action permission, plus an authoritative profile visibility provider for relationship reads.

Do not equate `UserId`, `PersonRef`, `OrganizationId`, driver IDs or other domain identifiers with `PartyId` based on UUID equality. Use explicit Ecosystem associations.

See [Security integration contract](docs/SECURITY-INTEGRATION.md). The Security adapter remains owned by `numou-security`; this repository verifies cross-repository compatibility without introducing a reverse dependency.

## Build

This repository uses the Numou framework parent and Ecosystem artifacts. The GitHub Actions workflows bootstrap the required parent, Foundation and Ecosystem reactors from the pinned Numou Core source revision before verifying Social Graph.

Local reactor command after bootstrapping the same contracts:

```bash
mvn -B -ntp -f pom.xml -pl social-graph-persistence-jdbc,social-graph-runtime-quarkus -am verify
```

## Scope boundaries

Social Graph owns social edges and graph-specific policy. It does not own CRM customer/supplier relationships, organization membership, workforce employment, driver/fleet assignment, identity credentials, profile data, content feeds or community membership. Integrate those capabilities through public contracts; do not duplicate their aggregates.

Social Feed, Community, Interaction, Discovery and Moderation are separate capability areas; do not grow the relationship graph into a general-purpose content or messaging backend.

## Event delivery

See [Outbox delivery protocol](docs/OUTBOX-DELIVERY.md) for claim/lease semantics, retry policy, host composition and current operational limitations. Social Graph does not depend on a broker or Notification; the host supplies `SocialGraphOutboxPublisher`.
