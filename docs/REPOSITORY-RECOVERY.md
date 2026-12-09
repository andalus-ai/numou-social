# Social Graph repository recovery and extraction contract

- Status: **M0 recovery required; implementation not yet present in this repository**
- Audited: 2026-12-09
- Repository: `andalus-ai/numou-social`
- Audited branch: `main`
- Audited commit: `b404d2f7c18cd92d480f854f372c8035131200e8`

## 1. Observed repository state

The audited `main` tree contains exactly one file: `README.md`. It does not contain:

- Maven parent or module POMs;
- Java/Kotlin source packages;
- database migrations;
- unit or integration tests;
- GitHub Actions workflows;
- the referenced `core/framework/social-graph` or `security/social-graph-adapter` module trees.

The README currently describes M1 and M2 implementation details and build commands as if those artifacts exist here. Those statements are historical capability documentation, not verified contents of this repository. Until source and executable verification are restored, do not advertise those milestones as implemented in this repository.

The repository has a single initial commit and only a `main` branch at the time of this audit. The current `andalus-ai/numu` main tree contains Social Graph architecture and milestone documents, but its recursive tree does not contain the former Social Graph source modules. GitHub code-search returning no result is not evidence that source never existed.

## 2. Historical contracts to preserve

The previous Numou architecture documentation establishes these constraints:

1. Ecosystem `PartyId` is the canonical person/organization reference; Social Graph must not create a second identity master.
2. `IdentitySubjectRef` is an issuer + subject pair. Resolve it through the tenant-scoped Ecosystem Party identity-association contract. Never cast or equate it with `UserId` or `PartyId`.
3. Identity association does not grant tenant membership or authorization. The host must provide trusted tenant context and a separate fail-closed authorization decision.
4. Social connections are not Ecosystem's commercial/organizational `PartyRelationship` semantics.
5. PostgreSQL is the authoritative store for relationship state and policy. Neo4j is optional and, if introduced, a rebuildable projection only.
6. BLOCK is stored directionally if convenient but enforced symmetrically. MUTE is viewer-owned and directional.
7. Relationship reads must be tenant-qualified, bounded, deterministically ordered and privacy-filtered. A cursor is not an authorization credential.
8. Notification owns inbox/delivery state; Social Graph contributes relationship policy through a public port/adapter, without cross-reading tables.
9. Domain/application contracts remain usable in standalone applications and modular monoliths. A separate microservice is a deployment choice, not a domain requirement.

Historical references in `andalus-ai/numu`:

- `docs/architecture/SOCIAL-GRAPH-FOUNDATION-ARCHITECTURE.md`
- `docs/architecture/SOCIAL-GRAPH-M0-CURRENT-MAIN-BASELINE.md`
- `docs/architecture/SOCIAL-GRAPH-M0-REPOSITORY-AUDIT.md`
- `docs/architecture/SOCIAL-GRAPH-M1-IMPLEMENTATION.md`
- `docs/architecture/SOCIAL-GRAPH-M1-CURRENT-MAIN-REVIEW.md`
- `.github/workflows/social-graph.yml`

These are historical design/audit references. Revalidate every dependency, path, version and API against the current target repositories before porting code.

## 3. Recovery sequence

### M0a — Source provenance and dependency inventory

- Locate the last source-bearing commit, branch, archive or release for the Social Graph modules.
- Recover the domain, SPI, application, PostgreSQL persistence, migrations and tests as a coherent source set.
- Recover the security composition adapter only after its dependencies and public APIs have been verified.
- Record source commit provenance and the mapping from old paths to new repository paths.
- Identify all external Maven artifacts and the exact repositories/versions needed to resolve them.
- Reconcile the README's historical claims against recovered source and tests.

**Gate:** no implementation code is declared recovered until the complete source set and provenance are available.

### M0b — Standalone repository build

- Establish a supported Java/Maven baseline from current Numou parent/BOM conventions.
- Create a small Maven reactor with explicit domain, SPI, application and PostgreSQL adapter boundaries, matching recovered module contracts rather than guessing artifact names.
- Ensure the domain module is framework/infrastructure-neutral.
- Add deterministic unit tests and PostgreSQL/Testcontainers integration tests.
- Add CI for the exact reactor and relevant PostgreSQL tests.
- Verify that a consumer can import the public artifacts without depending on the entire Numou monolith.

**Gate:** clean CI from the new repository, including transaction and tenant-isolation tests.

### M1 — Runtime and security composition

- Recompose authenticated command and relationship-read gateways using current Security and Ecosystem public contracts.
- Verify verified issuer/subject resolution, active Party checks, tenant membership, action permissions and fail-closed behavior.
- Verify Flyway discovery without forcing migrations on consumers.
- Verify connection lifecycle, idempotency, optimistic concurrency, append-only audit and outbox atomicity against PostgreSQL.

**Gate:** integration tests prove commit/rollback behavior and no cross-tenant reads or writes.

### M2 — Relationship policy and read hardening

- Restore FOLLOW/BLOCK/MUTE as separate directed relationship semantics, not as states of bilateral connection.
- Enforce symmetric BLOCK and directional MUTE against authoritative PostgreSQL state.
- Add bounded keyset-paginated follower/following reads with tenant/owner/direction-bound cursors.
- Require host-provided visibility/consent policy before returning relationship references.
- Integrate Notification only through its public delivery-policy port.

**Gate:** policy, privacy filtering, cursor behavior, block enforcement and notification suppression are integration-tested.

## 4. Explicit non-goals for the recovery milestone

- Do not introduce a mandatory Neo4j dependency.
- Do not expose unrestricted graph traversal, arbitrary Cypher, public discovery or follower counts before privacy and authorization contracts are implemented.
- Do not duplicate Party, Person, Organization, Customer, Worker, Driver or Vehicle data.
- Do not infer Party mappings from UUID equality.
- Do not introduce Kafka, a broker relay or a separate microservice without an operational requirement.
- Do not claim source parity based only on README text or architecture documents.

## 5. Acceptance checklist

- [ ] Source-bearing upstream commit/archive located and recorded.
- [ ] All recovered files have provenance and a path mapping.
- [ ] Maven dependency closure verified against current repositories.
- [ ] Standalone reactor and Java baseline established.
- [ ] Domain/application/infrastructure dependency boundaries checked.
- [ ] PostgreSQL migrations and integration tests restored.
- [ ] Tenant isolation, authorization, idempotency and outbox atomicity verified.
- [ ] CI runs on pull requests and main.
- [ ] README accurately reflects code that exists and tests that have run.
