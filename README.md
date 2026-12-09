# Numou Social Graph

> **Repository status (2026-12-09): extraction recovery required.** The current `main` tree contains this README only; the Maven modules, Java sources, migrations, tests and CI described below are not yet present in this repository. The M1/M2 sections are retained as historical capability contracts and must not be treated as proof of a working build here. See [Repository recovery and extraction contract](docs/REPOSITORY-RECOVERY.md).

Numou Social Graph is intended to be a reusable, application-neutral social relationship capability. It references canonical Ecosystem Parties and keeps social relationships distinct from identity, organization membership, CRM and operational domain relationships.

## Historical capability contract

The following sections preserve the intended behavior from the former Numou implementation/design. Each item must be revalidated against recovered source, current dependency APIs and executable tests before being marked implemented in this repository.

## Current scope

- Canonical Ecosystem Party references (`PartyId`); no duplicate person or organization identity.
- Tenant-scoped bilateral connection lifecycle: request, accept, reject, cancel, remove.
- Verified issuer/subject resolution through tenant-scoped Party identity association, followed by an active canonical Party check.
- Separate fail-closed authorization; identity association alone does not grant tenant membership or capability permission.
- Tenant-scoped idempotency protected by command fingerprints.
- Optimistic version checks and PostgreSQL uniqueness for open unordered Party pairs within a tenant.
- Append-only, actor-attributed lifecycle audit history.
- Atomic PostgreSQL transaction for relationship state, idempotency, audit and durable outbox intent.
- PostgreSQL authoritative; Neo4j optional and not a runtime dependency.

## Historical host composition and security

The HTTP/messaging host must authenticate requests and obtain tenant, issuer and subject from verified security context. These values must never be copied from untrusted command-body fields. The host must resolve the canonical Party through explicit tenant-scoped identity association and separately enforce tenant membership and action permission. A Party ID is not authorization.

Do not infer identity equivalence from UUID equality between `UserId`, `PersonRef`, `OrganizationId`, driver IDs or `PartyId`. Social Graph consumes only explicit, validated mappings and canonical Party references.

## Historical reliability and non-goals

- The outbox is an atomic event-intent store; broker relay/CDC and operational DLQ controls are separate concerns.
- No public discovery, unrestricted graph traversal, feed, profile service, cross-tenant federation or mandatory Neo4j runtime is part of the initial vertical slice.
- Consent, visibility and data-subject erasure policy must be integrated before public discovery or social read APIs are exposed.

## Historical authenticated command gateway

The former design describes an authenticated command gateway that derives tenant from verified Numou `SecurityContext`, obtains issuer/subject from a verified identity provider, and accepts only business command data. Hosts remain responsible for authentication, verified claims, datasource configuration, migration policy and membership snapshot freshness.

## Historical security permissions

The former design used action-scoped permissions:

- `REQUEST_CONNECTION` requires `social-graph.create`.
- `MANAGE_CONNECTION` requires `social-graph.perform`.
- Relationship reads require `social-graph.read`.

These names and role mappings must be checked against the current Security capability before restoring the adapter. Never accept tenant, issuer, subject or actor Party identity from an untrusted command body.

## Historical build commands (not runnable in this repository yet)

The previous monorepo documented these commands; they are not valid here until the Maven modules are restored and dependency paths are verified:

```bash
mvn -B -ntp -f core/framework/pom.xml -pl social-graph -am verify
mvn -B -ntp -f security/pom.xml -pl social-graph-adapter -am verify
```

## M2 relationship lifecycle contract

M2 defines separate directed `FOLLOW`, `BLOCK` and `MUTE` relationships. It does not overload bilateral `SocialConnection` approval state. Candidate behavior includes canonical source/target Party references, tenant ownership, provenance, bounded metadata, effective windows, versioned ACTIVE/REMOVED lifecycle and source-Party-owned removal.

A BLOCK edge may be stored with its actor as source, but enforcement must check both endpoint orientations. MUTE is viewer-owned and directional.

## M2d authoritative relationship policy

The historical policy contract evaluates PostgreSQL rows and effective-time windows:

- **BLOCK:** either Party's active block suppresses interaction between the pair.
- **MUTE:** only the viewer-to-author edge applies.
- Effective windows are inclusive at `valid_from` and exclusive at `valid_until`.
- Every lookup is tenant-qualified; self-pairs are not blocked or muted.
- Feed suppression combines symmetric block and viewer-owned mute but is not a complete visibility decision.

Consumers must still enforce their own authorization, profile visibility, consent, moderation and retention policies. Security-critical policy decisions must not rely solely on an eventually consistent graph projection.

## M2e privacy-aware relationship reads

The historical contract provides bounded following/follower reads over active, effective FOLLOW edges. Queries are tenant-qualified and deterministically ordered newest-first. Keyset cursors are opaque continuation markers bound to tenant, list owner and direction; they are not authorization credentials. Page size is bounded to 1–100. Hosts must provide fail-closed visibility/consent policy, authorize the list owner and independently check each returned Party. Results contain only canonical Party references and relationship timestamps, not profile/contact data.

## M2f interaction and delivery policy

The historical policy intents are `FOLLOW`, `MESSAGE`, `COMMENT`, `INVITE`, `ENDORSE`, `FEED_DELIVERY` and `NOTIFICATION_DELIVERY`. Every intent checks symmetric BLOCK first. Only feed and notification delivery consult viewer-owned MUTE. An ALLOWED result is only a relationship-policy result; consumers must still authorize and validate their own action. Suppression must not delete durable notification/activity intent or audit history.

## M2g notification delivery integration

Notification owns inbox and delivery-job state; Social Graph owns BLOCK/MUTE semantics. Integrate through Notification's public delivery-policy port, resolving recipients to canonical tenant-scoped Parties. Do not assume Notification recipient IDs equal Party IDs or read Notification persistence tables directly. Suppressed delivery remains durable; policy infrastructure failures must not bypass checks.

## Historical authenticated relationship reads

The former design requires the viewer Party to be resolved from trusted tenant and verified issuer/subject context. Callers must not supply the viewer Party ID. The profile owner is only a target; profile visibility and block policy remain mandatory. Relationship results must not contain profile/contact PII.

## Further implementation

See [Repository recovery and extraction contract](docs/REPOSITORY-RECOVERY.md) for source recovery, dependency inventory, build restoration and milestone acceptance criteria.
