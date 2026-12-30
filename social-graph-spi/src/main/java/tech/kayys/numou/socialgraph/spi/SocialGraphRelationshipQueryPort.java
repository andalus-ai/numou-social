package tech.kayys.numou.socialgraph.spi;

import io.smallrye.mutiny.Uni;
import tech.kayys.numou.ecosystem.domain.party.PartyId;
import tech.kayys.numou.foundation.domain.tenant.TenantId;

import java.time.Instant;
import java.util.List;

/** Tenant-scoped, bounded queries over social relationships. */
public interface SocialGraphRelationshipQueryPort {
    Uni<SocialGraphRelationshipQueryPage> findFollowing(
            TenantId tenantId, PartyId follower, Instant at, String cursor, int limit);

    Uni<SocialGraphRelationshipQueryPage> findFollowers(
            TenantId tenantId, PartyId followed, Instant at, String cursor, int limit);

    /**
     * Returns Parties that currently have an ACTIVE bilateral connection with
     * both endpoints. This is intentionally a bounded preview, not a general
     * graph traversal or a paginated export API.
     *
     * <p>Legacy adapters remain source-compatible but fail closed until they
     * implement the query.</p>
     */
    default Uni<List<SocialGraphMutualConnection>> findMutualConnections(
            TenantId tenantId, PartyId first, PartyId second, int limit) {
        return Uni.createFrom().failure(
                new UnsupportedOperationException("Mutual connection queries are not supported by this adapter"));
    }
}
