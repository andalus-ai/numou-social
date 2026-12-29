# Social Graph outbox delivery

## Ownership and guarantee

Social Graph writes relationship/connection state, audit records and outbox
intent in one PostgreSQL transaction. Delivery is a separate application
process using `SocialGraphOutboxDispatcher`, a host-provided
`SocialGraphOutboxPublisher`, and the JDBC
`SocialGraphOutboxDeliveryStore`.

The guarantee is **at-least-once**. A process can publish successfully and
crash before its acknowledgement commits; the event will be delivered again
after its lease expires. Every consumer must deduplicate by `eventId` (and
apply its own transactionally idempotent side effects). The producer does not
claim exactly-once delivery.

Social Graph has no dependency on Notification, Kafka, RabbitMQ, or another
transport. A composed host supplies the publisher adapter and scheduler.

## Claim and ordering protocol

1. A dispatcher claims due rows in one PostgreSQL statement.
2. Claims use `FOR UPDATE SKIP LOCKED`, a bounded batch, a lease deadline and
   a fresh fencing token.
3. A later event for the same tenant, aggregate type and aggregate ID is not
   claimable while an earlier event remains unpublished.
4. The publisher is called sequentially within the claimed batch.
5. Successful publication is acknowledged only if the lease token still
   matches and the lease has not expired.
6. Failure clears the lease and schedules another attempt, or moves the row to
   the dead-letter state after the persisted attempt count reaches the policy
   limit.

A dead-lettered earlier event intentionally blocks later events for the same
aggregate. This preserves aggregate order rather than silently skipping a
failed transition. Operators must inspect the failure before any future
redrive mechanism releases that aggregate stream.

The lease token fences workers after a claim is reclaimed. A stale worker
cannot acknowledge or reschedule the newer worker's claim.

## Retry policy

`SocialGraphOutboxDispatchPolicy.defaults()` currently uses:

- batch size: 100 (store maximum: 500);
- lease duration: 30 seconds;
- maximum attempts: 8;
- exponential retry delay: 2 seconds base, capped at 15 minutes.

The attempt count increments when a row is claimed, not when a publisher
throws. Thus the configured maximum includes the first delivery attempt.
Publisher failures are recorded in `last_error` (up to 2,000 characters).
The host should monitor due backlog, expired leases, oldest unpublished event,
and dead-letter count.

The dispatcher receives the claim timestamp from its scheduler and uses an
injected `Clock` for acknowledgement/failure timestamps. This matters because
lease checks must use the actual completion time, not the time the batch began.

## Host composition

- Provide a `SocialGraphOutboxPublisher` adapter that maps the versioned
  `SocialGraphOutboxEvent` envelope to the host's durable event transport.
- Schedule `SocialGraphOutboxDispatcher.dispatchBatch(now, policy)` from a
  managed worker or scheduled job. Do not run blocking JDBC on an event loop;
  the JDBC adapter schedules work on Mutiny's worker pool.
- Make consumer handlers idempotent by `eventId`.
- Treat payload schema version and event type as compatibility contracts.
- Do not perform network publication inside the Social Graph write transaction.

## Dead-letter inspection and redrive

The JDBC operations store exposes tenant-scoped dead-letter inspection and
redrive. Inspection returns event metadata and the last failure, not the event
payload. Redrive requires a non-blank verified operator subject and an
operator-supplied reason. It resets the delivery attempt counter, clears the
terminal marker and schedules the event immediately; the action and previous
attempt/error state are written to an append-only audit table in the same
transaction.

The operations port is not an authorization boundary. A host must authorize a
specific outbox-management capability for the tenant before calling it and
must derive the operator subject from verified security context. Never expose
the store directly to an untrusted HTTP or messaging caller. Redrive preserves
aggregate ordering: later events remain blocked until the redriven event is
successfully published.

## Current limitations / next hardening

The initial delivery slice provides claim, acknowledgement, retry,
dead-letter inspection and audited redrive. Metrics/health indicators,
scheduler deployment wiring, and a concrete Notification adapter remain
follow-up work. Do not manually clear leases or dead-letter timestamps in
production.
