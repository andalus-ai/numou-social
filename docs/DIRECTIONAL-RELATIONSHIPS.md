# Directional social relationships

M2 defines one directed edge, keyed by tenant, source Party and target Party.
It does not replace bilateral SocialConnection requests.

- Follow is directional.
- Block is directional in storage but symmetric in pair-level policy: either
  direction blocks effective following and relationship-mediated reads.
- Mute is directional and independent.
- Repeated state-setting commands do not increment aggregate version.
- Blocking preserves follow/mute intent; unblocking removes only the override.

V2 adds tenant-scoped directed-edge uniqueness, reverse lookup indexes,
optimistic version storage, tenant-scoped command idempotency, immutable audit,
and reuse of the existing transactional outbox. Application commands and
fail-closed read policy remain separate milestones. Security adapter activation
requires its expected contracts and cross-repository CI.
