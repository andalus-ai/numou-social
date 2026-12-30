package tech.kayys.numou.socialgraph.application;

import io.smallrye.mutiny.Uni;
import tech.kayys.numou.ecosystem.domain.party.PartyId;
import tech.kayys.numou.foundation.domain.tenant.TenantId;
import tech.kayys.numou.socialgraph.spi.SocialGraphMutualConnection;
import tech.kayys.numou.socialgraph.spi.SocialGraphRelationshipQueryPort;
import tech.kayys.numou.socialgraph.spi.SocialGraphRelationshipQueryPage;
import tech.kayys.numou.socialgraph.spi.SocialGraphRelationshipVisibilityPort;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Privacy-aware relationship reader.
 *
 * <p>Visibility and block policy are evaluated in bounded page-level batches.
 * The host supplies authoritative profile visibility and consent policy. BLOCK
 * is enforced symmetrically. Only Party references are returned, never profile
 * or contact fields.</p>
 */
public final class SocialGraphRelationshipReadService {
    private static final int MAX_PAGE_SIZE = 100;
    private static final int MAX_MUTUAL_CONNECTION_PREVIEW = 50;

    private final SocialGraphRelationshipQueryPort queries;
    private final SocialGraphRelationshipVisibilityPort visibility;
    private final SocialGraphPolicyService policies;
    private final Clock clock;

    public SocialGraphRelationshipReadService(
            SocialGraphRelationshipQueryPort queries,
            SocialGraphRelationshipVisibilityPort visibility,
            SocialGraphPolicyService policies,
            Clock clock) {
        this.queries = Objects.requireNonNull(queries, "queries cannot be null");
        this.visibility = Objects.requireNonNull(visibility, "visibility cannot be null");
        this.policies = Objects.requireNonNull(policies, "policies cannot be null");
        this.clock = Objects.requireNonNull(clock, "clock cannot be null");
    }

    /** A Party's own following list. */
    public Uni<SocialGraphRelationshipReadPage> following(
            TenantId tenantId, PartyId viewer, String cursor, int limit) {
        return read(tenantId, viewer, viewer, cursor, limit, true);
    }

    /** Followers of a profile, subject to both profile-owner and follower visibility. */
    public Uni<SocialGraphRelationshipReadPage> followers(
            TenantId tenantId, PartyId viewer, PartyId profileOwner, String cursor, int limit) {
        return read(tenantId, viewer, profileOwner, cursor, limit, false);
    }

    /**
     * Bounded preview of Parties actively connected to both the authenticated
     * viewer and the requested profile owner. Relationship-context visibility
     * is a separate host decision and fails closed by default.
     */
    public Uni<List<SocialGraphMutualConnectionReadEntry>> mutualConnections(
            TenantId tenantId, PartyId viewer, PartyId profileOwner, int limit) {
        Objects.requireNonNull(tenantId, "tenantId cannot be null");
        Objects.requireNonNull(viewer, "viewer cannot be null");
        Objects.requireNonNull(profileOwner, "profileOwner cannot be null");
        if (limit < 1 || limit > MAX_MUTUAL_CONNECTION_PREVIEW) {
            throw new IllegalArgumentException(
                    "limit must be between 1 and " + MAX_MUTUAL_CONNECTION_PREVIEW);
        }
        if (viewer.equals(profileOwner)) {
            return Uni.createFrom().item(List.<SocialGraphMutualConnectionReadEntry>of());
        }
        return visibility.canViewRelationshipContext(tenantId, viewer, profileOwner)
                .flatMap(contextVisible -> {
                    if (!Boolean.TRUE.equals(contextVisible)) {
                        return Uni.createFrom().item(List.<SocialGraphMutualConnectionReadEntry>of());
                    }
                    return policies.isBlocked(tenantId, viewer, profileOwner)
                            .flatMap(blocked -> {
                                if (Boolean.TRUE.equals(blocked)) {
                                    return Uni.createFrom().item(List.<SocialGraphMutualConnectionReadEntry>of());
                                }
                                return queries.findMutualConnections(tenantId, viewer, profileOwner, limit)
                                        .flatMap(mutuals -> filterVisibleMutuals(
                                                tenantId, viewer, profileOwner, mutuals));
                            });
                });
    }

    private Uni<List<SocialGraphMutualConnectionReadEntry>> filterVisibleMutuals(
            TenantId tenantId, PartyId viewer, PartyId profileOwner,
            List<SocialGraphMutualConnection> mutuals) {
        Objects.requireNonNull(mutuals, "mutual connections cannot be null");
        List<SocialGraphMutualConnection> safeMutuals = mutuals.stream()
                .filter(Objects::nonNull)
                .filter(item -> !viewer.equals(item.partyId()))
                .filter(item -> !profileOwner.equals(item.partyId()))
                .collect(java.util.stream.Collectors.collectingAndThen(
                        java.util.stream.Collectors.toMap(
                                SocialGraphMutualConnection::partyId,
                                item -> item,
                                (first, ignored) -> first,
                                java.util.LinkedHashMap::new),
                        map -> List.copyOf(map.values())));
        if (safeMutuals.isEmpty()) {
            return Uni.createFrom().item(List.<SocialGraphMutualConnectionReadEntry>of());
        }
        List<PartyId> candidates = safeMutuals.stream()
                .map(SocialGraphMutualConnection::partyId).toList();
        return visibility.canViewProfiles(tenantId, viewer, candidates)
                .flatMap(visibleToViewer -> visibility.canViewProfiles(tenantId, profileOwner, candidates)
                        .flatMap(visibleToOwner -> policies.blockedParties(tenantId, viewer, candidates)
                                .flatMap(blockedWithViewer -> policies.blockedParties(
                                        tenantId, profileOwner, candidates)
                                        .map(blockedWithOwner -> safeMutuals.stream()
                                                .filter(item -> Boolean.TRUE.equals(
                                                        visibleToViewer.get(item.partyId())))
                                                .filter(item -> Boolean.TRUE.equals(
                                                        visibleToOwner.get(item.partyId())))
                                                .filter(item -> !blockedWithViewer.contains(item.partyId()))
                                                .filter(item -> !blockedWithOwner.contains(item.partyId()))
                                                .map(item -> new SocialGraphMutualConnectionReadEntry(
                                                        item.partyId(), item.connectedAt()))
                                                .toList()))));
    }

    private Uni<SocialGraphRelationshipReadPage> read(
            TenantId tenantId, PartyId viewer, PartyId relationshipOwner,
            String cursor, int limit, boolean outgoing) {
        Objects.requireNonNull(tenantId, "tenantId cannot be null");
        Objects.requireNonNull(viewer, "viewer cannot be null");
        Objects.requireNonNull(relationshipOwner, "relationshipOwner cannot be null");
        if (limit < 1 || limit > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("limit must be between 1 and " + MAX_PAGE_SIZE);
        }
        Instant now = clock.instant();
        return visibility.canViewProfile(tenantId, viewer, relationshipOwner)
                .flatMap(ownerVisible -> {
                    if (!Boolean.TRUE.equals(ownerVisible)) {
                        return Uni.createFrom().item(new SocialGraphRelationshipReadPage(List.of(), null));
                    }
                    return policies.isBlocked(tenantId, viewer, relationshipOwner)
                            .flatMap(blocked -> {
                                if (Boolean.TRUE.equals(blocked)) {
                                    return Uni.createFrom().item(
                                            new SocialGraphRelationshipReadPage(List.of(), null));
                                }
                                Uni<SocialGraphRelationshipQueryPage> raw = outgoing
                                        ? queries.findFollowing(tenantId, relationshipOwner, now, cursor, limit)
                                        : queries.findFollowers(tenantId, relationshipOwner, now, cursor, limit);
                                return raw.flatMap(page -> filterVisible(tenantId, viewer, page)
                                        .map(items -> new SocialGraphRelationshipReadPage(items, page.nextCursor())));
                            });
                });
    }

    private Uni<List<SocialGraphRelationshipReadEntry>> filterVisible(
            TenantId tenantId, PartyId viewer, SocialGraphRelationshipQueryPage page) {
        List<PartyId> candidates = page.items().stream()
                .map(item -> item.partyId())
                .filter(partyId -> !viewer.equals(partyId))
                .distinct()
                .toList();
        if (candidates.isEmpty()) {
            return Uni.createFrom().item(List.<SocialGraphMutualConnectionReadEntry>of());
        }
        // Two page-level policy calls replace up to 2N sequential checks.
        return visibility.canViewProfiles(tenantId, viewer, candidates)
                .flatMap(visible -> policies.blockedParties(tenantId, viewer, candidates)
                        .map(blocked -> page.items().stream()
                                .filter(item -> Boolean.TRUE.equals(visible.get(item.partyId())))
                                .filter(item -> !blocked.contains(item.partyId()))
                                .map(item -> new SocialGraphRelationshipReadEntry(
                                        item.relationshipId(), item.partyId(), item.createdAt()))
                                .toList()));
    }
}
