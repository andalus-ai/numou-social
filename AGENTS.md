# Numou Social Contributor and Agent Guidelines

These rules apply to all changes in this repository.

## Before changing code

1. Read this file, the capability contract in `docs/REPOSITORY-RECOVERY.md`, and applicable architecture decisions in `docs/adr/`.
2. Inspect the actual source tree, Maven reactor, tests, migrations and CI before assuming an implementation exists.
3. Treat README milestone descriptions as claims to verify against source and executable tests, not as proof by themselves.
4. Prefer one coherent milestone PR with explicit acceptance criteria. Do not add speculative scaffolding.

## Capability ownership

- Social Graph owns social relationship semantics: connection requests, follow, block, mute, and graph-specific policy.
- Ecosystem Party remains the canonical person/organization reference. Social Graph must not create duplicate person or organization master records.
- Identity owns authentication identity. Resolve a Party through explicit tenant-scoped identity association; never infer equivalence from matching UUIDs.
- Organization, Workforce, CRM, Mobility, Logistics, Jobs, Marketplace and other domains own their business lifecycle and eligibility rules. Integrate through documented public ports and explicit identifier mappings.
- Social Graph must not own customer, worker, driver, vehicle, employment, vacancy, order, payment, commercial partnership or operational reputation state.
- PostgreSQL/JDBC is the implemented baseline profile. Neo4j may be an authoritative alternative only when an approved ADR and complete transactional/operational parity tests establish it. Never dual-write authoritative graph state.

## Security and privacy

- Tenant scope and actor identity must come from trusted host security context, never untrusted request fields.
- Identity association is not tenant membership or authorization. Authorization must be explicit and fail closed.
- All persistence reads and writes, idempotency keys, cursors, caches, projections and outbox processing must preserve tenant scope.
- A Party ID, relationship ID, cursor or graph path is never authorization.
- BLOCK enforcement must be symmetric even if stored as a directed edge. MUTE is viewer-owned/directional.
- Public discovery, profile hydration, graph traversal, counts, export and deletion require explicit visibility, consent, moderation and data-retention policy checks.
- Never expose PII owned by Party/profile capabilities through graph relationship APIs.

## Engineering boundaries

- Domain code must not depend on JDBC, Hibernate, Quarkus, CDI, HTTP, Kafka, Neo4j or vendor SDKs.
- Cross-capability dependencies must use public contracts; never access another capability's persistence tables or private implementation.
- Keep command state, idempotency, audit and outbox intent atomic where the use case requires it.
- Use versioned events/contracts, bounded pagination, deterministic ordering and observable retry/terminal-failure behavior.
- Do not add distributed graph infrastructure, generic unbounded traversal APIs, or a microservice without a concrete product/operational requirement.
- A selected persistence backend owns its complete transaction boundary, including state, idempotency, audit and outbox intent.

## Verification and reporting

- Run the narrowest relevant Maven reactor first, then relevant integration tests and CI.
- Do not claim tests, builds, migrations, CI, deployment or source recovery succeeded without tool evidence.
- Do not weaken or remove tests to obtain a green build.
- Report exact commands, outcomes, skipped tests and environment limitations.
- Do not merge PRs or make destructive changes without explicit user authorization.
