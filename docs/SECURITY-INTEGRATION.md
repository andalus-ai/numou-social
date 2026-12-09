# Security host integration contract

## Supported in M1

Social Graph exposes a public composition boundary through
`SocialGraphCommandFacade.compose(...)`. The factory wires the package-private
command service while leaving infrastructure and trust decisions to the host.

Required trusted ports:

- `SocialGraphUnitOfWork`: atomic PostgreSQL state, idempotency, audit and outbox.
- `PartyDirectoryPort`: confirms canonical Ecosystem Party activity.
- `SocialGraphActorResolver`: resolves verified issuer/subject + tenant to a
  canonical Party; must never infer Party identity from matching UUIDs.
- `SocialGraphAuthorizationPort`: fail-closed capability authorization.
- `Clock`: explicit time source for deterministic behavior and tests.

The host must derive tenant and issuer/subject from a verified security context.
Never accept tenant, principal, issuer or subject from caller-controlled command
fields. The facade rejects missing identity associations and cross-tenant
resolver results before command execution.

## Current Security repository status

`andalus-ai/numou-security/social-graph-adapter` already contains:

- a bridge from verified request security context to the Security domain context;
- OIDC issuer/subject extraction from the validated JWT principal;
- tenant-membership and `social-graph:create/perform/read` permission checks;
- authenticated connection command and relationship-read gateways;
- tests for missing context, missing identity, cross-tenant context and denied
  permissions.

However, the Security root Maven reactor currently excludes this adapter from
its release module list. Its current implementation also expects later Social
Graph contracts for `SocialRelationship`, follow/block/mute commands, policy
ports and relationship-read pages. Those contracts are not part of the
recovered M1 source.

Do not add the adapter to a release reactor until those dependencies are
implemented and both repositories verify together. Do not weaken the Security
gateway by accepting caller-supplied tenant or identity data to make the
composition compile.

## Next integration gates

1. Add directional Follow, Block and Mute domain behavior with tenant-scoped
   persistence, idempotency, audit and outbox.
2. Add relationship query and visibility-policy ports; default to deny when
   the host has no authoritative profile visibility implementation.
3. Align the Social Graph public command/read facades with the Security adapter.
4. Add a cross-repository CI workflow that checks out pinned Social Graph and
   Security revisions and verifies the adapter against the public contracts.
5. Only then enable `social-graph-adapter` in the Security release reactor.
