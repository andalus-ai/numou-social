# Security host integration contract

## Supported Social Graph contracts

Social Graph exposes a public application boundary through
`SocialGraphCommandFacade.compose(...)` and
`SocialGraphRelationshipReadFacade`. The internal command and read services
remain behind the application boundary; hosts provide trusted identity,
authorization, persistence and profile-visibility adapters.

Current supported behavior:

- M1: tenant-scoped bilateral connection lifecycle (request, accept, reject,
  cancel and remove).
- M2: directed FOLLOW, BLOCK and MUTE edges, including inverse commands,
  idempotency-key serialization, audit and transactional outbox.
- M3: privacy-aware following/follower reads, block-aware filtering, bounded
  keyset pagination and signed cursors.
- M6: a bounded mutual-connection preview over ACTIVE bilateral connections.
  It is distinct from follower/following intersections and is exposed through
  the authenticated relationship read facade.

Required trusted ports and adapters:

- `SocialGraphUnitOfWork`: atomic PostgreSQL state, idempotency, audit and
  outbox persistence.
- `PartyDirectoryPort`: confirms canonical Ecosystem Party activity.
- `SocialGraphActorResolver`: resolves verified issuer/subject + tenant to a
  canonical Party; never infer Party identity from matching UUIDs.
- `SocialGraphAuthorizationPort`: fail-closed capability authorization.
- `SocialGraphRelationshipQueryPort` and
  `SocialGraphRelationshipPolicyPort`: tenant-scoped relationship reads and
  graph policy checks.
- `SocialGraphRelationshipVisibilityPort`: authoritative profile visibility
  and consent decisions. Missing or ambiguous visibility providers must deny
  reads; following a Party is not permission to view that Party's profile.
  Mutual-connection previews additionally require an explicit
  `canViewRelationshipContext` decision. The default implementation returns
  false, so a host must opt in deliberately. Before results are returned, the
  host's profile-visibility policy is evaluated from both the viewer's and
  profile owner's perspectives, and block policy is applied against both.
- `Clock`: explicit time source for deterministic behavior and tests.

The host must derive tenant and issuer/subject from verified security context.
Never accept tenant, principal, issuer or subject from caller-controlled command
fields. The facade rejects missing identity associations and cross-tenant
resolver results before command execution.

## Numou Security adapter

`andalus-ai/numou-security/social-graph-adapter` provides the host-side
integration:

- OIDC issuer/subject extraction from the validated JWT principal;
- tenant-membership and `social-graph:create/perform/read` permission checks;
- authenticated connection and Follow/Block/Mute command gateways;
- authenticated following/follower read gateways;
- the Social Graph application facade now exposes mutual-connection previews;
  a host gateway should expose this only after its visibility provider
  implements explicit relationship-context policy. The existing adapter's
  default is intentionally deny.
- CDI composition of Social Graph command, query and policy ports;
- fail-closed relationship reads when an authoritative visibility provider is
  absent.

The Security root Maven reactor intentionally keeps this optional adapter out
of its normal release module list. Its dependency on Social Graph is an
integration boundary, not a reason for Social Graph to depend on Security.

## Cross-repository verification

The `Security Adapter Compatibility` workflow in this repository checks the
Social Graph revision under test against the current `main` branch of
`andalus-ai/numou-security`. It bootstraps the pinned Numou Core build
contracts, installs the Social Graph reactor artifacts, builds the Security
core modules required by the optional adapter, and runs that adapter's tests.
Unrelated Security capability modules are intentionally excluded from this
compatibility gate; the adapter remains outside the Security release reactor.

This compatibility workflow is a prerequisite for enabling the adapter in
Security's release reactor. It does not itself change Security's release
composition. Keep tenant and identity derivation inside the trusted Security
boundary; never weaken gateways to accept caller-supplied tenant or identity
data to make composition compile.

## Persistence and privacy invariants

- PostgreSQL/JDBC is the implemented baseline for the first Preneur rollout.
  A first-class authoritative Neo4j profile remains a proposal in ADR-001 and
  requires complete transactional and operational parity before production
  enablement. Never dual-write authoritative graph state.
- BLOCK enforcement is symmetric even though the stored edge is directed;
  MUTE remains directional and viewer-owned.
- Relationship IDs, cursors and graph paths are not authorization.
- Profile visibility, consent, moderation and retention remain explicit policy
  decisions; do not expose unrestricted graph traversal or cross-tenant
  discovery.
