# Social Graph source recovery

## Provenance

The implementation in this repository was recovered from the historical `andalus-ai/numu` repository at commit:

- `173002fcf95e3f314c38efb02caeefb0c0fdc6c8`
- Historical integration PR: [#1746](https://github.com/andalus-ai/numu/pull/1746)
- Original source root: `core/framework/social-graph/`

The recovered source includes 35 files across the domain, SPI, application and JDBC persistence modules, including the original domain/application/JDBC tests and Flyway migration.

## Included

- Social connection lifecycle aggregate and status.
- Application command facade, service, actor resolver, Party directory and authorization ports.
- Explicit Ecosystem identity association and active Party adapters.
- Transactional JDBC unit of work.
- Tenant-scoped idempotency, append-only audit and outbox event contracts.
- PostgreSQL migration and Testcontainers integration test.
- Domain and application unit tests.

## Deliberately excluded

The old repository also contained `security/social-graph-adapter`. It is not copied into this capability repository because it is a host/security integration adapter, not Social Graph domain ownership. Its authentication and authorization integration must be reconciled with the current standalone `numou-security` contracts in a later integration milestone.

No Neo4j code was found in this M1 source. PostgreSQL remains authoritative.

## Extraction changes

- Moved the historical `core/framework/social-graph` module contents to this repository root.
- Retained the four Maven modules and their original package names.
- Changed the root aggregator's parent resolution from a relative path inside the old monorepo to the published Numou framework parent (`relativePath` is empty).
- Added this provenance record and updated the repository README.

## CI dependency bootstrap

The initial standalone CI workflow checks out Numou Core at `caea2eadf58562b8655d310d909fcf3177f76c9e` and installs, in dependency order, the shared Maven parent, framework aggregator, Foundation and Ecosystem reactors. It then runs the Social Graph Maven reactor including the PostgreSQL/Testcontainers integration test. The pinned revision makes the dependency source reproducible; update it deliberately when Core contracts change.

## Verification status

This is a source recovery, not a claim that the extracted repository already builds. The historical implementation record states that its Maven reactor and PostgreSQL/Testcontainers verification were still pending at the time. The new CI workflow is the executable verification gate; its first run must pass before M1 is considered complete. The extracted repository must verify:

1. Framework parent and Ecosystem artifact resolution from the configured package repository.
2. Full Maven reactor compilation and unit tests.
3. PostgreSQL/Testcontainers migration, transaction, rollback, tenant-isolation, uniqueness and audit-immutability tests.
4. Host authentication-context and fail-closed authorization composition.

Do not mark M1 complete until those checks pass in this repository.
