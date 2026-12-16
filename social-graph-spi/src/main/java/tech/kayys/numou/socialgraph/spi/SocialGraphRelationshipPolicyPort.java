package tech.kayys.numou.socialgraph.spi;

import io.smallrye.mutiny.Multi;
import io.smallrye.mutiny.Uni;
import tech.kayys.numou.ecosystem.domain.party.PartyId;
import tech.kayys.numou.foundation.domain.tenant.TenantId;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Authoritative, tenant-scoped relationship policy lookups.
 * BLOCK is symmetric at enforcement time even though its stored edge is directed.
 * MUTE is directional: viewer mutes author.
 */
public interface SocialGraphRelationshipPolicyPort {
    Uni<Boolean> isBlocked(TenantId tenantId, PartyId first, PartyId second, Instant at);
    Uni<Boolean> isMuted(TenantId tenantId, PartyId viewer, PartyId author, Instant at);

    /**
     * Returns the targets blocked with the viewer in either direction.
     * Production adapters should override this with a single bounded query.
     * This compatibility implementation keeps older host adapters correct.
     */
    default Uni<Set<PartyId>> blockedParties(
            TenantId tenantId, PartyId viewer, List<PartyId> candidates, Instant at) {
        Objects.requireNonNull(tenantId, "tenantId cannot be null");
        Objects.requireNonNull(viewer, "viewer cannot be null");
        Objects.requireNonNull(candidates, "candidates cannot be null");
        Objects.requireNonNull(at, "at cannot be null");
        List<PartyId> distinct = candidates.stream().distinct()
                .filter(candidate -> !viewer.equals(candidate)).toList();
        return Multi.createFrom().iterable(distinct)
                .onItem().transformToUniAndConcatenate(candidate ->
                        isBlocked(tenantId, viewer, candidate, at)
                                .map(blocked -> blocked ? Optional.of(candidate) : Optional.<PartyId>empty()))
                .collect().asList()
                .map(results -> results.stream().flatMap(Optional::stream).collect(Collectors.toUnmodifiableSet()));
    }
}
