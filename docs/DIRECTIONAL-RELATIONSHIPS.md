# Directional social relationships

M2 introduces the domain model for one directed edge, keyed by tenant, source
Party and target Party. It does not replace bilateral SocialConnection requests.

## Independent dimensions

- Follow is directional: A following B does not imply B follows A.
- Block is directional in storage but symmetric in pair-level policy: a block
  in either direction suppresses effective following and must deny
  relationship-mediated reads/interactions.
- Mute is directional and independent from follow and block.
- Repeated state-setting commands are domain-idempotent and do not increment
  aggregate version.
- Transitions are immutable, versioned and reject timestamps moving backwards.

Blocking preserves directed follow/mute flags as intent/history. Effective
following is false while either direction is blocked. Unblock does not create
a follow; it removes only the block override.

## Persistence and application boundary

This increment is domain-only. It does not yet expose HTTP commands,
persistence, outbox/audit writes, or Security adapter integration. Follow-up
gates: tenant-scoped unique edge storage, optimistic concurrency, transactional
idempotency/audit/outbox, fail-closed read policy, and PostgreSQL integration
tests. Keep the Security adapter excluded until those contracts are implemented
and verified.