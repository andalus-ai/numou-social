package tech.kayys.numou.socialgraph.application;

import io.smallrye.mutiny.Uni;
import org.junit.jupiter.api.Test;
import tech.kayys.numou.ecosystem.domain.party.PartyId;
import tech.kayys.numou.foundation.domain.tenant.TenantId;
import tech.kayys.numou.socialgraph.spi.SocialGraphMutualConnection;
import tech.kayys.numou.socialgraph.spi.SocialGraphRelationshipPolicyPort;
import tech.kayys.numou.socialgraph.spi.SocialGraphRelationshipQueryPort;
import tech.kayys.numou.socialgraph.spi.SocialGraphRelationshipQueryPage;
import tech.kayys.numou.socialgraph.spi.SocialGraphRelationshipVisibilityPort;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SocialGraphMutualConnectionReadServiceTest {
    private static final Instant NOW = Instant.parse("2026-12-01T10:00:00Z");

    @Test
    void filtersHiddenAndBlockedMutualPartiesAndPreservesQueryOrder() {
        TenantId tenant = TenantId.generate();
        PartyId viewer = PartyId.generate();
        PartyId profileOwner = PartyId.generate();
        PartyId visible = PartyId.generate();
        PartyId hidden = PartyId.generate();
        PartyId blocked = PartyId.generate();
        PartyId blockedByProfileOwner = PartyId.generate();

        SocialGraphRelationshipQueryPort queries = queryPort(List.of(
                new SocialGraphMutualConnection(visible, NOW),
                new SocialGraphMutualConnection(hidden, NOW.minusSeconds(1)),
                new SocialGraphMutualConnection(blocked, NOW.minusSeconds(2)),
                new SocialGraphMutualConnection(blockedByProfileOwner, NOW.minusSeconds(3))));
        SocialGraphRelationshipVisibilityPort visibility = new SocialGraphRelationshipVisibilityPort() {
            @Override public Uni<Boolean> canViewProfile(TenantId t, PartyId v, PartyId owner) {
                return Uni.createFrom().item(true);
            }
            @Override public Uni<Boolean> canViewRelationshipContext(TenantId t, PartyId v, PartyId owner) {
                return Uni.createFrom().item(true);
            }
            @Override public Uni<java.util.Map<PartyId, Boolean>> canViewProfiles(
                    TenantId t, PartyId v, List<PartyId> owners) {
                return Uni.createFrom().item(java.util.Map.of(
                        visible, true, hidden, false, blocked, true, blockedByProfileOwner, true));
            }
        };
        SocialGraphRelationshipPolicyPort policies = new SocialGraphRelationshipPolicyPort() {
            @Override public Uni<Boolean> isBlocked(TenantId t, PartyId a, PartyId b, Instant at) {
                return Uni.createFrom().item(false);
            }
            @Override public Uni<Boolean> isMuted(TenantId t, PartyId v, PartyId a, Instant at) {
                return Uni.createFrom().item(false);
            }
            @Override public Uni<Set<PartyId>> blockedParties(
                    TenantId t, PartyId v, List<PartyId> candidates, Instant at) {
                return Uni.createFrom().item(v.equals(viewer)
                        ? Set.of(blocked) : Set.of(blockedByProfileOwner));
            }
        };
        var service = new SocialGraphRelationshipReadService(
                queries, visibility, new SocialGraphPolicyService(policies,
                Clock.fixed(NOW, ZoneOffset.UTC)), Clock.fixed(NOW, ZoneOffset.UTC));

        var result = service.mutualConnections(tenant, viewer, profileOwner, 10).await().indefinitely();

        assertThat(result).extracting(SocialGraphMutualConnectionReadEntry::partyId)
                .containsExactly(visible);
    }

    @Test
    void deniesContextByDefaultAndDoesNotQueryWhenOwnerIsBlocked() {
        TenantId tenant = TenantId.generate();
        PartyId viewer = PartyId.generate();
        PartyId owner = PartyId.generate();
        AtomicBoolean queried = new AtomicBoolean();

        SocialGraphRelationshipQueryPort queries = new SocialGraphRelationshipQueryPort() {
            @Override public Uni<SocialGraphRelationshipQueryPage> findFollowing(
                    TenantId t, PartyId p, Instant at, String cursor, int limit) {
                return Uni.createFrom().item(new SocialGraphRelationshipQueryPage(List.of(), null));
            }
            @Override public Uni<SocialGraphRelationshipQueryPage> findFollowers(
                    TenantId t, PartyId p, Instant at, String cursor, int limit) {
                return Uni.createFrom().item(new SocialGraphRelationshipQueryPage(List.of(), null));
            }
            @Override public Uni<List<SocialGraphMutualConnection>> findMutualConnections(
                    TenantId t, PartyId first, PartyId second, int limit) {
                queried.set(true);
                return Uni.createFrom().item(List.of());
            }
        };
        SocialGraphRelationshipVisibilityPort visibility = new SocialGraphRelationshipVisibilityPort() {
            @Override public Uni<Boolean> canViewProfile(TenantId t, PartyId v, PartyId p) {
                return Uni.createFrom().item(true);
            }
            @Override public Uni<Boolean> canViewRelationshipContext(TenantId t, PartyId v, PartyId p) {
                return Uni.createFrom().item(true);
            }
        };
        var service = new SocialGraphRelationshipReadService(
                queries,
                visibility,
                new SocialGraphPolicyService(new SocialGraphRelationshipPolicyPort() {
                    @Override public Uni<Boolean> isBlocked(TenantId t, PartyId a, PartyId b, Instant at) {
                        return Uni.createFrom().item(true);
                    }
                    @Override public Uni<Boolean> isMuted(TenantId t, PartyId v, PartyId a, Instant at) {
                        return Uni.createFrom().item(false);
                    }
                }, Clock.fixed(NOW, ZoneOffset.UTC)),
                Clock.fixed(NOW, ZoneOffset.UTC));

        var result = service.mutualConnections(tenant, viewer, owner, 10).await().indefinitely();

        assertThat(result).isEmpty();
        assertThat(queried).isFalse();
    }

    @Test
    void validatesBoundAndDoesNotRevealMutualConnectionsWhenContextIsPrivate() {
        TenantId tenant = TenantId.generate();
        PartyId viewer = PartyId.generate();
        PartyId owner = PartyId.generate();
        AtomicBoolean queried = new AtomicBoolean();
        SocialGraphRelationshipQueryPort queries = new SocialGraphRelationshipQueryPort() {
            @Override public Uni<SocialGraphRelationshipQueryPage> findFollowing(
                    TenantId t, PartyId p, Instant at, String cursor, int limit) {
                return Uni.createFrom().item(new SocialGraphRelationshipQueryPage(List.of(), null));
            }
            @Override public Uni<SocialGraphRelationshipQueryPage> findFollowers(
                    TenantId t, PartyId p, Instant at, String cursor, int limit) {
                return Uni.createFrom().item(new SocialGraphRelationshipQueryPage(List.of(), null));
            }
            @Override public Uni<List<SocialGraphMutualConnection>> findMutualConnections(
                    TenantId t, PartyId first, PartyId second, int limit) {
                queried.set(true);
                return Uni.createFrom().item(List.of());
            }
        };
        SocialGraphRelationshipVisibilityPort visibility = (t, v, p) ->
                Uni.createFrom().item(true);
        var service = new SocialGraphRelationshipReadService(
                queries, visibility,
                new SocialGraphPolicyService(new SocialGraphRelationshipPolicyPort() {
                    @Override public Uni<Boolean> isBlocked(TenantId t, PartyId a, PartyId b, Instant at) {
                        return Uni.createFrom().item(false);
                    }
                    @Override public Uni<Boolean> isMuted(TenantId t, PartyId v, PartyId a, Instant at) {
                        return Uni.createFrom().item(false);
                    }
                }, Clock.fixed(NOW, ZoneOffset.UTC)), Clock.fixed(NOW, ZoneOffset.UTC));

        assertThat(service.mutualConnections(tenant, viewer, owner, 10).await().indefinitely()).isEmpty();
        assertThat(queried).isFalse();
        assertThatThrownBy(() -> service.mutualConnections(tenant, viewer, owner, 51))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static SocialGraphRelationshipQueryPort queryPort(List<SocialGraphMutualConnection> mutuals) {
        return new SocialGraphRelationshipQueryPort() {
            @Override public Uni<SocialGraphRelationshipQueryPage> findFollowing(
                    TenantId t, PartyId p, Instant at, String cursor, int limit) {
                return Uni.createFrom().item(new SocialGraphRelationshipQueryPage(List.of(), null));
            }
            @Override public Uni<SocialGraphRelationshipQueryPage> findFollowers(
                    TenantId t, PartyId p, Instant at, String cursor, int limit) {
                return Uni.createFrom().item(new SocialGraphRelationshipQueryPage(List.of(), null));
            }
            @Override public Uni<List<SocialGraphMutualConnection>> findMutualConnections(
                    TenantId t, PartyId first, PartyId second, int limit) {
                return Uni.createFrom().item(mutuals.stream().limit(limit).toList());
            }
        };
    }
}
