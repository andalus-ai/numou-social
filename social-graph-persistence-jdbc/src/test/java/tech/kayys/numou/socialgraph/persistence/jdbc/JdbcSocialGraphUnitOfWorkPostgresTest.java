package tech.kayys.numou.socialgraph.persistence.jdbc;

import org.junit.jupiter.api.Test;
import org.flywaydb.core.Flyway;
import org.postgresql.ds.PGSimpleDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import tech.kayys.numou.ecosystem.domain.party.PartyId;
import tech.kayys.numou.foundation.domain.tenant.TenantId;
import tech.kayys.numou.socialgraph.domain.SocialConnection;
import tech.kayys.numou.socialgraph.domain.SocialConnectionId;
import tech.kayys.numou.socialgraph.domain.SocialRelationship;
import tech.kayys.numou.socialgraph.domain.SocialRelationshipId;
import tech.kayys.numou.socialgraph.domain.SocialRelationshipType;
import tech.kayys.numou.socialgraph.spi.SocialGraphIdempotencyRecord;
import tech.kayys.numou.socialgraph.spi.SocialGraphOutboxEvent;
import tech.kayys.numou.socialgraph.spi.SocialRelationshipIdempotencyRecord;
import tech.kayys.numou.socialgraph.spi.SocialRelationshipAuditRecord;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Instant;
import java.util.UUID;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers(disabledWithoutDocker = true)
class JdbcSocialGraphUnitOfWorkPostgresTest {
    @Container
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @Test
    void persistsRelationshipsWithTenantIsolationAndOptimisticRemoval() throws Exception {
        DataSource dataSource = dataSource();
        migrate(dataSource);
        JdbcSocialGraphUnitOfWork uow = new JdbcSocialGraphUnitOfWork(dataSource);
        TenantId tenant = TenantId.generate();
        TenantId otherTenant = TenantId.generate();
        PartyId source = PartyId.generate();
        PartyId target = PartyId.generate();
        Instant now = Instant.parse("2026-11-05T00:00:00Z");
        SocialRelationship relationship = SocialRelationship.create(
                SocialRelationshipId.generate(), tenant, SocialRelationshipType.FOLLOW,
                source, target, now, now, null, "manual", java.util.Map.of("channel", "community", "campaign", "m2"));

        uow.execute(tx -> { tx.insertRelationship(relationship); return null; }).await().indefinitely();

        assertThat(uow.execute(tx -> tx.findRelationship(tenant, relationship.id())).await().indefinitely())
                .hasValueSatisfying(found -> {
                    assertThat(found.id()).isEqualTo(relationship.id());
                    assertThat(found.metadata()).containsAllEntriesOf(relationship.metadata());
                    assertThat(found.provenance()).isEqualTo("manual");
                });
        assertThat(uow.execute(tx -> tx.findRelationship(otherTenant, relationship.id())).await().indefinitely())
                .isEmpty();
        assertThat(uow.execute(tx -> tx.findActiveRelationship(
                tenant, SocialRelationshipType.FOLLOW, source, target)).await().indefinitely())
                .hasValueSatisfying(found -> assertThat(found.id()).isEqualTo(relationship.id()));

        SocialRelationship removed = relationship.remove(source, now.plusSeconds(30));
        uow.execute(tx -> { tx.updateRelationship(removed, relationship.version()); return null; })
                .await().indefinitely();

        assertThat(uow.execute(tx -> tx.findRelationship(tenant, relationship.id())).await().indefinitely())
                .hasValueSatisfying(found -> {
                    assertThat(found.status()).isEqualTo(removed.status());
                    assertThat(found.version()).isEqualTo(1);
                    assertThat(found.removedAt()).isEqualTo(removed.removedAt());
                });
        assertThat(uow.execute(tx -> tx.findActiveRelationship(
                tenant, SocialRelationshipType.FOLLOW, source, target)).await().indefinitely())
                .isEmpty();
    }

    @Test
    void concurrentCommandsWithSameTenantKeyCommitOneRelationshipAndOneSetOfSideEffects() throws Exception {
        DataSource dataSource = dataSource();
        migrate(dataSource);
        JdbcSocialGraphUnitOfWork uow = new JdbcSocialGraphUnitOfWork(dataSource);
        TenantId tenant = TenantId.generate();
        PartyId actor = PartyId.generate();
        PartyId target = PartyId.generate();
        String key = "concurrent-follow-key";
        String fingerprint = "FOLLOW:" + actor + ":" + target;
        Instant now = Instant.parse("2026-12-01T00:00:00Z");
        CountDownLatch firstHasLock = new CountDownLatch(1);
        CountDownLatch releaseFirst = new CountDownLatch(1);
        CountDownLatch secondIsStarting = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);

        try {
            Future<Boolean> first = executor.submit(() -> uow.execute(tx -> {
                tx.lockRelationshipIdempotency(tenant, key);
                firstHasLock.countDown();
                await(releaseFirst);
                if (tx.findRelationshipIdempotency(tenant, key).isPresent()) {
                    return false;
                }
                SocialRelationship relationship = SocialRelationship.create(
                        SocialRelationshipId.generate(), tenant, SocialRelationshipType.FOLLOW,
                        actor, target, now, now, null, "manual", java.util.Map.of());
                tx.insertRelationship(relationship);
                tx.saveRelationshipIdempotency(new SocialRelationshipIdempotencyRecord(
                        tenant, key, fingerprint, relationship.id(), now));
                tx.appendRelationshipAudit(new SocialRelationshipAuditRecord(
                        UUID.randomUUID(), tenant, relationship.id(), actor, "FOLLOW", key, now));
                tx.appendOutbox(new SocialGraphOutboxEvent(UUID.randomUUID(), tenant, actor,
                        "RELATIONSHIP", relationship.id().value(), relationship.version(),
                        "social-graph.relationship.follow.v1", 1, now,
                        "{\"relationshipId\":\"" + relationship.id() + "\"}"));
                return true;
            }).await().indefinitely());

            assertThat(firstHasLock.await(5, TimeUnit.SECONDS)).isTrue();
            Future<Boolean> second = executor.submit(() -> {
                secondIsStarting.countDown();
                return uow.execute(tx -> {
                    tx.lockRelationshipIdempotency(tenant, key);
                    return tx.findRelationshipIdempotency(tenant, key)
                            .map(record -> tx.findRelationship(tenant, record.relationshipId()).isPresent())
                            .orElse(false);
                }).await().indefinitely();
            });
            assertThat(secondIsStarting.await(5, TimeUnit.SECONDS)).isTrue();
            // Give the second worker time to reach PostgreSQL and block on the advisory lock.
            Thread.sleep(150);
            releaseFirst.countDown();

            assertThat(first.get(10, TimeUnit.SECONDS)).isTrue();
            assertThat(second.get(10, TimeUnit.SECONDS)).isTrue();
            assertThat(count(dataSource, "sg_relationship")).isEqualTo(1);
            assertThat(count(dataSource, "sg_relationship_command_idempotency")).isEqualTo(1);
            assertThat(count(dataSource, "sg_relationship_audit")).isEqualTo(1);
            assertThat(count(dataSource, "sg_outbox")).isEqualTo(1);
        } finally {
            releaseFirst.countDown();
            executor.shutdownNow();
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(5, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Timed out waiting to release the first transaction");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for concurrent transaction", interrupted);
        }
    }

    @Test
    void identicalIdempotencyKeysAreIsolatedAcrossTenants() throws Exception {
        DataSource dataSource = dataSource();
        migrate(dataSource);
        JdbcSocialGraphUnitOfWork uow = new JdbcSocialGraphUnitOfWork(dataSource);
        TenantId tenantA = TenantId.generate();
        TenantId tenantB = TenantId.generate();
        String sharedKey = "tenant-isolated-key";
        CountDownLatch tenantAHoldsLock = new CountDownLatch(1);
        CountDownLatch releaseTenantA = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<Boolean> first = executor.submit(() -> uow.execute(tx -> {
                tx.lockRelationshipIdempotency(tenantA, sharedKey);
                tenantAHoldsLock.countDown();
                await(releaseTenantA);
                return true;
            }).await().indefinitely());
            assertThat(tenantAHoldsLock.await(5, TimeUnit.SECONDS)).isTrue();

            Future<Boolean> second = executor.submit(() -> uow.execute(tx -> {
                tx.lockRelationshipIdempotency(tenantB, sharedKey);
                return true;
            }).await().indefinitely());

            assertThat(second.get(3, TimeUnit.SECONDS)).isTrue();
            releaseTenantA.countDown();
            assertThat(first.get(5, TimeUnit.SECONDS)).isTrue();
        } finally {
            releaseTenantA.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void rollbackReleasesRelationshipIdempotencyAdvisoryLock() throws Exception {
        DataSource dataSource = dataSource();
        migrate(dataSource);
        JdbcSocialGraphUnitOfWork uow = new JdbcSocialGraphUnitOfWork(dataSource);
        TenantId tenant = TenantId.generate();
        String key = "rollback-releases-lock";
        CountDownLatch firstHasLock = new CountDownLatch(1);
        CountDownLatch forceRollback = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<Boolean> first = executor.submit(() -> {
                try {
                    uow.execute(tx -> {
                        tx.lockRelationshipIdempotency(tenant, key);
                        firstHasLock.countDown();
                        await(forceRollback);
                        throw new IllegalStateException("intentional rollback");
                    }).await().indefinitely();
                    return false;
                } catch (RuntimeException expected) {
                    return true;
                }
            });
            assertThat(firstHasLock.await(5, TimeUnit.SECONDS)).isTrue();

            Future<Boolean> second = executor.submit(() -> uow.execute(tx -> {
                tx.lockRelationshipIdempotency(tenant, key);
                return true;
            }).await().indefinitely());

            forceRollback.countDown();
            assertThat(first.get(5, TimeUnit.SECONDS)).isTrue();
            assertThat(second.get(5, TimeUnit.SECONDS)).isTrue();
        } finally {
            forceRollback.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void commitsRelationshipIdempotencyAuditAndTypedOutboxAtomically() throws Exception {
        DataSource dataSource = dataSource();
        migrate(dataSource);
        JdbcSocialGraphUnitOfWork uow = new JdbcSocialGraphUnitOfWork(dataSource);
        TenantId tenant = TenantId.generate();
        PartyId actor = PartyId.generate();
        PartyId target = PartyId.generate();
        Instant now = Instant.parse("2026-11-06T00:00:00Z");
        SocialRelationship relationship = SocialRelationship.create(
                SocialRelationshipId.generate(), tenant, SocialRelationshipType.FOLLOW,
                actor, target, now, now, null, "manual", java.util.Map.of());

        uow.execute(tx -> {
            tx.insertRelationship(relationship);
            tx.saveRelationshipIdempotency(new SocialRelationshipIdempotencyRecord(
                    tenant, "follow-key", "FOLLOW:" + actor + ":" + target, relationship.id(), now));
            tx.appendRelationshipAudit(new SocialRelationshipAuditRecord(
                    UUID.randomUUID(), tenant, relationship.id(), actor, "FOLLOW", "follow-key", now));
            tx.appendOutbox(new SocialGraphOutboxEvent(UUID.randomUUID(), tenant, actor,
                    "RELATIONSHIP", relationship.id().value(), 0,
                    "social-graph.relationship.follow.v1", 1, now,
                    "{\"relationshipId\":\"" + relationship.id() + "\"}"));
            return null;
        }).await().indefinitely();

        assertThat(uow.execute(tx -> tx.findRelationship(tenant, relationship.id()))
                .await().indefinitely()).isPresent();
        assertThat(uow.execute(tx -> tx.findRelationshipIdempotency(tenant, "follow-key"))
                .await().indefinitely()).contains(new SocialRelationshipIdempotencyRecord(
                        tenant, "follow-key", "FOLLOW:" + actor + ":" + target, relationship.id(), now));
        assertThat(count(dataSource, "sg_relationship_audit")).isEqualTo(1);
        assertThat(count(dataSource, "sg_outbox")).isEqualTo(1);
        assertThat(count(dataSource, "sg_relationship_command_idempotency")).isEqualTo(1);
    }

    @Test
    void activeDirectedRelationshipUniquenessIsTenantScopedAndTypeScoped() throws Exception {
        DataSource dataSource = dataSource();
        migrate(dataSource);
        JdbcSocialGraphUnitOfWork uow = new JdbcSocialGraphUnitOfWork(dataSource);
        TenantId tenant = TenantId.generate();
        PartyId source = PartyId.generate();
        PartyId target = PartyId.generate();
        Instant now = Instant.parse("2026-11-05T00:00:00Z");
        SocialRelationship first = SocialRelationship.create(SocialRelationshipId.generate(), tenant,
                SocialRelationshipType.FOLLOW, source, target, now, now, null, "manual", java.util.Map.of());
        SocialRelationship duplicate = SocialRelationship.create(SocialRelationshipId.generate(), tenant,
                SocialRelationshipType.FOLLOW, source, target, now, now, null, "manual", java.util.Map.of());
        SocialRelationship reverse = SocialRelationship.create(SocialRelationshipId.generate(), tenant,
                SocialRelationshipType.FOLLOW, target, source, now, now, null, "manual", java.util.Map.of());
        SocialRelationship block = SocialRelationship.create(SocialRelationshipId.generate(), tenant,
                SocialRelationshipType.BLOCK, source, target, now, now, null, "manual", java.util.Map.of());

        uow.execute(tx -> { tx.insertRelationship(first); return null; }).await().indefinitely();
        assertThatThrownBy(() -> uow.execute(tx -> { tx.insertRelationship(duplicate); return null; }).await().indefinitely())
                .isInstanceOf(IllegalStateException.class);
        uow.execute(tx -> { tx.insertRelationship(reverse); tx.insertRelationship(block); return null; })
                .await().indefinitely();
        assertThat(count(dataSource, "sg_relationship")).isEqualTo(3);
    }

    @Test
    void commitsConnectionIdempotencyAndOutboxAtomically() throws Exception {
        DataSource dataSource = dataSource();
        migrate(dataSource);
        JdbcSocialGraphUnitOfWork uow = new JdbcSocialGraphUnitOfWork(dataSource);
        TenantId tenant = TenantId.generate();
        PartyId requester = PartyId.generate();
        PartyId recipient = PartyId.generate();
        Instant now = Instant.parse("2026-11-04T00:00:00Z");
        SocialConnection connection = SocialConnection.request(
                SocialConnectionId.generate(), tenant, requester, recipient, now);

        uow.execute(tx -> {
            tx.insertConnection(connection);
            tx.saveIdempotency(new SocialGraphIdempotencyRecord(tenant, "key-1",
                    "request:" + requester + ":" + recipient, connection.id(), now));
            tx.appendOutbox(new SocialGraphOutboxEvent(UUID.randomUUID(), tenant, requester, connection.id(),
                    0, "social-graph.connection.requested.v1", 1, now,
                    "{\"connectionId\":\"" + connection.id() + "\"}"));
            tx.appendAudit(new tech.kayys.numou.socialgraph.spi.SocialGraphAuditRecord(
                    UUID.randomUUID(), tenant, connection.id(), requester, null,
                    tech.kayys.numou.socialgraph.domain.SocialConnectionStatus.PENDING,
                    "REQUEST", "key-1", now));
            return null;
        }).await().indefinitely();

        assertThat(uow.execute(tx -> tx.findConnection(tenant, connection.id())).await().indefinitely()).isPresent();
        assertThat(uow.execute(tx -> tx.findIdempotency(tenant, "key-1")).await().indefinitely()).isPresent();
        assertThat(count(dataSource, "sg_outbox")).isEqualTo(1);
        assertThat(count(dataSource, "sg_connection_audit")).isEqualTo(1);
    }

    @Test
    void rollsBackConnectionIdempotencyAndOutboxTogetherWhenCallbackFails() throws Exception {
        DataSource dataSource = dataSource();
        migrate(dataSource);
        JdbcSocialGraphUnitOfWork uow = new JdbcSocialGraphUnitOfWork(dataSource);
        TenantId tenant = TenantId.generate();
        SocialConnection connection = SocialConnection.request(SocialConnectionId.generate(), tenant,
                PartyId.generate(), PartyId.generate(), Instant.parse("2026-11-04T00:00:00Z"));

        assertThatThrownBy(() -> uow.execute(tx -> {
            tx.insertConnection(connection);
            tx.saveIdempotency(new SocialGraphIdempotencyRecord(tenant, "rollback-key",
                    "fingerprint", connection.id(), Instant.parse("2026-11-04T00:00:00Z")));
            tx.appendOutbox(new SocialGraphOutboxEvent(UUID.randomUUID(), tenant, connection.requesterPartyId(), connection.id(),
                    0, "social-graph.connection.requested.v1", 1,
                    Instant.parse("2026-11-04T00:00:00Z"), "{\"rollback\":true}"));
            tx.appendAudit(new tech.kayys.numou.socialgraph.spi.SocialGraphAuditRecord(
                    UUID.randomUUID(), tenant, connection.id(), connection.requesterPartyId(), null,
                    tech.kayys.numou.socialgraph.domain.SocialConnectionStatus.PENDING,
                    "REQUEST", "rollback-key", Instant.parse("2026-11-04T00:00:00Z")));
            throw new IllegalStateException("simulated command failure");
        }).await().indefinitely()).isInstanceOf(IllegalStateException.class);

        assertThat(uow.execute(tx -> tx.findConnection(tenant, connection.id())).await().indefinitely()).isEmpty();
        assertThat(uow.execute(tx -> tx.findIdempotency(tenant, "rollback-key")).await().indefinitely()).isEmpty();
        assertThat(count(dataSource, "sg_outbox")).isZero();
        assertThat(count(dataSource, "sg_connection_audit")).isZero();
    }

    @Test
    void uniqueIndexRejectsReverseDuplicateOpenConnection() throws Exception {
        DataSource dataSource = dataSource();
        migrate(dataSource);
        JdbcSocialGraphUnitOfWork uow = new JdbcSocialGraphUnitOfWork(dataSource);
        TenantId tenant = TenantId.generate();
        PartyId first = PartyId.generate();
        PartyId second = PartyId.generate();
        Instant now = Instant.parse("2026-11-04T00:00:00Z");
        SocialConnection original = SocialConnection.request(SocialConnectionId.generate(), tenant, first, second, now);
        SocialConnection reverse = SocialConnection.request(SocialConnectionId.generate(), tenant, second, first, now);
        uow.execute(tx -> { tx.insertConnection(original); return null; }).await().indefinitely();

        assertThatThrownBy(() -> uow.execute(tx -> { tx.insertConnection(reverse); return null; }).await().indefinitely())
                .isInstanceOf(IllegalStateException.class);
        assertThat(count(dataSource, "sg_connection")).isEqualTo(1);
    }

    @Test
    void optimisticVersionCheckRejectsStaleTransition() throws Exception {
        DataSource dataSource = dataSource();
        migrate(dataSource);
        JdbcSocialGraphUnitOfWork uow = new JdbcSocialGraphUnitOfWork(dataSource);
        TenantId tenant = TenantId.generate();
        PartyId requester = PartyId.generate();
        PartyId recipient = PartyId.generate();
        Instant now = Instant.parse("2026-11-04T00:00:00Z");
        SocialConnection original = SocialConnection.request(SocialConnectionId.generate(), tenant, requester, recipient, now);
        uow.execute(tx -> { tx.insertConnection(original); return null; }).await().indefinitely();

        SocialConnection stored = uow.execute(tx -> tx.findConnection(tenant, original.id()).orElseThrow())
                .await().indefinitely();
        SocialConnection accepted = stored.accept(recipient, now.plusSeconds(1));
        uow.execute(tx -> { tx.updateConnection(accepted, stored.version()); return null; }).await().indefinitely();

        SocialConnection stale = original.cancel(requester, now.plusSeconds(2));
        assertThatThrownBy(() -> uow.execute(tx -> { tx.updateConnection(stale, original.version()); return null; })
                .await().indefinitely()).isInstanceOf(SocialGraphOptimisticConflictException.class);
    }

    @Test
    void auditRowsRejectUpdateAndDelete() throws Exception {
        DataSource dataSource = dataSource();
        migrate(dataSource);
        JdbcSocialGraphUnitOfWork uow = new JdbcSocialGraphUnitOfWork(dataSource);
        TenantId tenant = TenantId.generate();
        PartyId actor = PartyId.generate();
        SocialConnection connection = SocialConnection.request(SocialConnectionId.generate(), tenant,
                actor, PartyId.generate(), Instant.parse("2026-11-04T00:00:00Z"));
        uow.execute(tx -> {
            tx.insertConnection(connection);
            tx.appendAudit(new tech.kayys.numou.socialgraph.spi.SocialGraphAuditRecord(
                    UUID.randomUUID(), tenant, connection.id(), actor, null,
                    tech.kayys.numou.socialgraph.domain.SocialConnectionStatus.PENDING,
                    "REQUEST", "immutable-audit", Instant.parse("2026-11-04T00:00:00Z")));
            return null;
        }).await().indefinitely();

        assertThatThrownBy(() -> executeSql(dataSource,
                "UPDATE sg_connection_audit SET action = 'TAMPERED' WHERE idempotency_key = 'immutable-audit'"))
                .isInstanceOf(Exception.class);
        assertThatThrownBy(() -> executeSql(dataSource,
                "DELETE FROM sg_connection_audit WHERE idempotency_key = 'immutable-audit'"))
                .isInstanceOf(Exception.class);
        assertThat(count(dataSource, "sg_connection_audit")).isEqualTo(1);
    }

    @Test
    void connectionLookupIsTenantScoped() throws Exception {
        DataSource dataSource = dataSource();
        migrate(dataSource);
        JdbcSocialGraphUnitOfWork uow = new JdbcSocialGraphUnitOfWork(dataSource);
        TenantId tenant = TenantId.generate();
        SocialConnection connection = SocialConnection.request(SocialConnectionId.generate(), tenant,
                PartyId.generate(), PartyId.generate(), Instant.parse("2026-11-04T00:00:00Z"));
        uow.execute(tx -> { tx.insertConnection(connection); return null; }).await().indefinitely();

        assertThat(uow.execute(tx -> tx.findConnection(TenantId.generate(), connection.id())).await().indefinitely()).isEmpty();
        assertThat(uow.execute(tx -> tx.findConnection(tenant, connection.id())).await().indefinitely()).isPresent();
    }

    @Test
    void samePartyPairAndConnectionIdRemainIsolatedAcrossTenants() throws Exception {
        DataSource dataSource = dataSource();
        migrate(dataSource);
        JdbcSocialGraphUnitOfWork uow = new JdbcSocialGraphUnitOfWork(dataSource);
        TenantId tenantA = TenantId.generate();
        TenantId tenantB = TenantId.generate();
        PartyId requester = PartyId.generate();
        PartyId recipient = PartyId.generate();
        SocialConnectionId sharedConnectionId = SocialConnectionId.generate();
        Instant now = Instant.parse("2026-11-04T00:00:00Z");

        SocialConnection connectionA = SocialConnection.request(
                sharedConnectionId, tenantA, requester, recipient, now);
        SocialConnection connectionB = SocialConnection.request(
                sharedConnectionId, tenantB, requester, recipient, now.plusSeconds(1));

        uow.execute(tx -> {
            tx.insertConnection(connectionA);
            tx.saveIdempotency(new SocialGraphIdempotencyRecord(
                    tenantA, "same-key", "request:" + requester + ":" + recipient,
                    sharedConnectionId, now));
            return null;
        }).await().indefinitely();
        uow.execute(tx -> {
            tx.insertConnection(connectionB);
            tx.saveIdempotency(new SocialGraphIdempotencyRecord(
                    tenantB, "same-key", "request:" + requester + ":" + recipient,
                    sharedConnectionId, now.plusSeconds(1)));
            return null;
        }).await().indefinitely();

        assertStoredConnection(uow.execute(tx -> tx.findConnection(tenantA, sharedConnectionId))
                .await().indefinitely(), connectionA);
        assertStoredConnection(uow.execute(tx -> tx.findConnection(tenantB, sharedConnectionId))
                .await().indefinitely(), connectionB);
        assertStoredConnection(uow.execute(tx -> tx.findOpenConnection(tenantA, requester, recipient))
                .await().indefinitely(), connectionA);
        assertStoredConnection(uow.execute(tx -> tx.findOpenConnection(tenantB, requester, recipient))
                .await().indefinitely(), connectionB);
        assertThat(uow.execute(tx -> tx.findIdempotency(tenantA, "same-key"))
                .await().indefinitely()).contains(new SocialGraphIdempotencyRecord(
                        tenantA, "same-key", "request:" + requester + ":" + recipient,
                        sharedConnectionId, now));
        assertThat(uow.execute(tx -> tx.findIdempotency(tenantB, "same-key"))
                .await().indefinitely()).contains(new SocialGraphIdempotencyRecord(
                        tenantB, "same-key", "request:" + requester + ":" + recipient,
                        sharedConnectionId, now.plusSeconds(1)));
    }

    private static void assertStoredConnection(Optional<SocialConnection> actual, SocialConnection expected) {
        assertThat(actual).hasValueSatisfying(stored -> {
            assertThat(stored.id()).isEqualTo(expected.id());
            assertThat(stored.tenantId()).isEqualTo(expected.tenantId());
            assertThat(stored.requesterPartyId()).isEqualTo(expected.requesterPartyId());
            assertThat(stored.recipientPartyId()).isEqualTo(expected.recipientPartyId());
            assertThat(stored.requestedAt()).isEqualTo(expected.requestedAt());
            assertThat(stored.status()).isEqualTo(expected.status());
        });
    }

    @Test
    void canonicalPairOrderingMatchesPostgresUuidOrderingAndSupportsReverseLookup() throws Exception {
        DataSource dataSource = dataSource();
        migrate(dataSource);
        JdbcSocialGraphUnitOfWork uow = new JdbcSocialGraphUnitOfWork(dataSource);
        TenantId tenant = TenantId.generate();
        // Java UUID.compareTo treats the high bit as signed; PostgreSQL UUID
        // ordering and canonical string ordering place 0x00 before 0x80.
        PartyId lower = new PartyId(UUID.fromString("00000000-0000-0000-0000-000000000001"));
        PartyId higher = new PartyId(UUID.fromString("80000000-0000-0000-0000-000000000001"));
        Instant now = Instant.parse("2026-11-04T00:00:00Z");
        SocialConnection connection = SocialConnection.request(
                SocialConnectionId.generate(), tenant, lower, higher, now);

        uow.execute(tx -> { tx.insertConnection(connection); return null; }).await().indefinitely();

        assertThat(uow.execute(tx -> tx.findOpenConnection(tenant, higher, lower))
                .await().indefinitely()).isPresent();
    }

    @Test
    void persistsRelationshipIdempotencyAuditAndOutboxAtomically() throws Exception {
        DataSource ds=dataSource(); migrate(ds); JdbcSocialGraphUnitOfWork uow=new JdbcSocialGraphUnitOfWork(ds);
        TenantId tenant=TenantId.generate(); PartyId actor=PartyId.generate(), target=PartyId.generate();
        Instant now=Instant.parse("2026-12-09T00:00:00Z");
        SocialRelationship relationship=SocialRelationship.create(SocialRelationshipId.generate(),tenant,actor,target,now).follow(now.plusSeconds(1));
        uow.execute(tx -> {
            tx.insertRelationship(relationship);
            tx.saveRelationshipIdempotency(new SocialRelationshipIdempotencyRecord(tenant,"follow-1","follow:"+actor+":"+target,relationship.id(),now));
            tx.appendRelationshipAudit(new SocialRelationshipAuditRecord(UUID.randomUUID(),tenant,relationship.id(),actor,"FOLLOW",true,false,false,"follow-1",now.plusSeconds(1)));
            tx.appendRelationshipOutbox(new SocialRelationshipOutboxEvent(UUID.randomUUID(),tenant,actor,relationship.id(),relationship.version(),"social-graph.relationship.followed.v1",1,now.plusSeconds(1),"{}"));
            return null;
        }).await().indefinitely();
        assertThat(uow.execute(tx -> tx.findRelationship(tenant,actor,target)).await().indefinitely()).contains(relationship);
        assertThat(uow.execute(tx -> tx.findRelationshipIdempotency(tenant,"follow-1")).await().indefinitely()).isPresent();
        assertThat(count(ds,"sg_relationship_audit")).isEqualTo(1);
        assertThat(count(ds,"sg_outbox")).isEqualTo(1);
    }

    @Test
    void relationshipWritesRollbackTogether() throws Exception {
        DataSource ds=dataSource(); migrate(ds); JdbcSocialGraphUnitOfWork uow=new JdbcSocialGraphUnitOfWork(ds);
        TenantId tenant=TenantId.generate(); PartyId actor=PartyId.generate(), target=PartyId.generate();
        Instant now=Instant.parse("2026-12-09T00:00:00Z");
        SocialRelationship relationship=SocialRelationship.create(SocialRelationshipId.generate(),tenant,actor,target,now);
        assertThatThrownBy(() -> uow.execute(tx -> {
            tx.insertRelationship(relationship);
            tx.saveRelationshipIdempotency(new SocialRelationshipIdempotencyRecord(tenant,"rollback-follow","fingerprint",relationship.id(),now));
            tx.appendRelationshipAudit(new SocialRelationshipAuditRecord(UUID.randomUUID(),tenant,relationship.id(),actor,"FOLLOW",false,false,false,"rollback-follow",now));
            tx.appendRelationshipOutbox(new SocialRelationshipOutboxEvent(UUID.randomUUID(),tenant,actor,relationship.id(),0,"social-graph.relationship.created.v1",1,now,"{}"));
            throw new IllegalStateException("rollback relationship command");
        }).await().indefinitely()).isInstanceOf(IllegalStateException.class);
        assertThat(uow.execute(tx -> tx.findRelationship(tenant,actor,target)).await().indefinitely()).isEmpty();
        assertThat(uow.execute(tx -> tx.findRelationshipIdempotency(tenant,"rollback-follow")).await().indefinitely()).isEmpty();
        assertThat(count(ds,"sg_relationship_audit")).isZero();
        assertThat(count(ds,"sg_outbox")).isZero();
    }

    @Test
    void relationshipUpdateUsesOptimisticVersionAndTenantScope() throws Exception {
        DataSource ds=dataSource(); migrate(ds); JdbcSocialGraphUnitOfWork uow=new JdbcSocialGraphUnitOfWork(ds);
        TenantId tenant=TenantId.generate(); PartyId actor=PartyId.generate(), target=PartyId.generate();
        Instant now=Instant.parse("2026-12-09T00:00:00Z");
        SocialRelationship original=SocialRelationship.create(SocialRelationshipId.generate(),tenant,actor,target,now);
        uow.execute(tx->{tx.insertRelationship(original);return null;}).await().indefinitely();
        SocialRelationship stored=uow.execute(tx->tx.findRelationship(tenant,actor,target).orElseThrow()).await().indefinitely();
        SocialRelationship changed=stored.follow(now.plusSeconds(1));
        uow.execute(tx->{tx.updateRelationship(changed,stored.version());return null;}).await().indefinitely();
        assertThat(uow.execute(tx->tx.findRelationship(TenantId.generate(),actor,target)).await().indefinitely()).isEmpty();
        assertThatThrownBy(()->uow.execute(tx->{tx.updateRelationship(original,0);return null;}).await().indefinitely())
                .isInstanceOf(SocialGraphOptimisticConflictException.class);
    }

    @Test
    void relationshipAuditIsAppendOnly() throws Exception {
        DataSource ds=dataSource(); migrate(ds); JdbcSocialGraphUnitOfWork uow=new JdbcSocialGraphUnitOfWork(ds);
        TenantId tenant=TenantId.generate(); PartyId actor=PartyId.generate(), target=PartyId.generate();
        Instant now=Instant.parse("2026-12-09T00:00:00Z");
        SocialRelationship relationship=SocialRelationship.create(SocialRelationshipId.generate(),tenant,actor,target,now);
        uow.execute(tx->{tx.insertRelationship(relationship);tx.appendRelationshipAudit(new SocialRelationshipAuditRecord(UUID.randomUUID(),tenant,relationship.id(),actor,"MUTE",false,false,true,"mute-1",now));return null;}).await().indefinitely();
        assertThatThrownBy(()->executeSql(ds,"UPDATE sg_relationship_audit SET action='TAMPERED' WHERE idempotency_key='mute-1'")).isInstanceOf(Exception.class);
        assertThatThrownBy(()->executeSql(ds,"DELETE FROM sg_relationship_audit WHERE idempotency_key='mute-1'")).isInstanceOf(Exception.class);
    }

    private DataSource dataSource() {
        PGSimpleDataSource source = new PGSimpleDataSource();
        source.setURL(POSTGRES.getJdbcUrl());
        source.setUser(POSTGRES.getUsername());
        source.setPassword(POSTGRES.getPassword());
        return source;
    }

    private void migrate(DataSource dataSource) throws Exception {
        Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load().migrate();
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement()) {
            statement.execute("TRUNCATE TABLE sg_outbox, sg_command_idempotency, sg_connection_audit, sg_connection, sg_relationship CASCADE");
        }
    }

    private void executeSql(DataSource dataSource, String sql) throws Exception {
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private long count(DataSource dataSource, String table) throws Exception {
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement();
             var result = statement.executeQuery("SELECT COUNT(*) FROM " + table)) {
            result.next();
            return result.getLong(1);
        }
    }
}
