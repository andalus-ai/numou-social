# Numou Social Graph

Reusable social-relationship capability for Numou. The initial recovered implementation is a PostgreSQL-backed connection foundation over canonical Ecosystem `PartyId` references.

## Repository status

- **Recovered:** M1 domain, SPI, application, PostgreSQL JDBC adapter, Flyway migration and tests.
- **Not yet verified here:** standalone Maven resolution/build, PostgreSQL/Testcontainers execution, release packaging and host-runtime composition.
- **Not included in this repository:** the optional Security host adapter. It belongs at the Security integration boundary and must be aligned with the current `numou-security` contracts.
- **Authoritative persistence:** PostgreSQL. Neo4j is not required and must remain an optional, rebuildable projection if introduced later.

The source was recovered from the historical `andalus-ai/numu` Social Graph implementation at commit `173002fcf95e3f314c38efb02caeefb0c0fdc6c8` (M1 Ecosystem identity adapter integration). See [source recovery record](docs/SOURCE-RECOVERY.md).

## Module layout

```text
social-graph-domain/          # connection lifecycle and domain invariants
social-graph-spi/             # transaction, audit, idempotency and outbox contracts
social-graph-application/     # command facade, authorization and Party resolution ports
social-graph-persistence-jdbc/ # PostgreSQL unit of work, migration and adapter tests
```

## M1 behavior recovered

- Tenant-scoped bilateral connection lifecycle: request, accept, reject, cancel and remove.
- Canonical Ecosystem Party references; no duplicate Person or Organization identity.
- Actor resolution through an explicit tenant-scoped issuer/subject-to-Party association.
- Authorization port checked before Party validation or persistence. Identity association alone is not tenant membership or permission.
- Tenant-scoped idempotency with command-fingerprint protection.
- Optimistic version checks and duplicate pending/active pair protection.
- Append-only actor-attributed audit history.
- Connection state, idempotency, audit and durable outbox intent committed in one JDBC transaction.

## Security boundary

A host must authenticate requests and derive tenant, issuer and subject only from verified security context. Never accept them from request bodies, headers or query parameters as caller-controlled identity. The host must provide a fail-closed `SocialGraphAuthorizationPort` that verifies tenant membership and action permission.

Do not equate `UserId`, `PersonRef`, `OrganizationId`, driver IDs or other domain identifiers with `PartyId` based on UUID equality. Use explicit Ecosystem associations.

## Build

This repository uses the Numou framework parent and Ecosystem artifacts. The GitHub Actions workflow bootstraps the required parent, Foundation and Ecosystem reactors from the pinned Numou Core source revision before verifying Social Graph. Run the same bootstrap sequence locally or configure equivalent published artifacts before running:

```bash
mvn -B -ntp -f pom.xml -pl social-graph-persistence-jdbc -am verify
```

The original source verification record explicitly did not claim an M1 build or PostgreSQL/Testcontainers pass. Treat the build above as the target command until it is run successfully in this extracted repository.

## Security host integration

Use `SocialGraphCommandFacade.compose(...)` to compose the M1 command service
from trusted host ports without exposing the internal service implementation.
See [Security integration contract](docs/SECURITY-INTEGRATION.md) for the
verified-context requirements and the current cross-repository compatibility
gates. The Security adapter is not yet enabled in its release reactor because
its Follow/Block/Mute and relationship-read dependencies belong to later
Social Graph milestones.

## Scope boundaries

Social Graph owns social edges and their policy lifecycle. It does not own CRM customer/supplier relationships, organization membership, workforce employment, driver/fleet assignment, identity credentials, profiles, content feeds or community membership. Integrate those capabilities through public contracts; do not duplicate their aggregates.

Follow/block/mute, privacy-aware reads, notification suppression, feed, graph projection and public APIs are later milestones. Do not expose unrestricted graph traversal or cross-tenant relationship discovery.
