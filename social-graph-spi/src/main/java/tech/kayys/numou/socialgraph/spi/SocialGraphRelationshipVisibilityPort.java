package tech.kayys.numou.socialgraph.spi;

import io.smallrye.mutiny.Multi;
import io.smallrye.mutiny.Uni;
import tech.kayys.numou.ecosystem.domain.party.PartyId;
import tech.kayys.numou.foundation.domain.tenant.TenantId;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Host-owned profile visibility/consent decision.
 * Implementations must fail closed and evaluate ownership, profile visibility,
 * consent, moderation and tenant-sharing policy. Social Graph does not infer
 * visibility from the existence of a FOLLOW edge.
 */
public interface SocialGraphRelationshipVisibilityPort {
    Uni<Boolean> canViewProfile(TenantId tenantId, PartyId viewer, PartyId profileOwner);

    /**
     * Explicit permission to reveal relationship context for a profile owner.
     * Hosts must override this to opt in; the default is fail-closed so a
     * profile being viewable does not automatically expose its connections.
     */
    default Uni<Boolean> canViewRelationshipContext(
            TenantId tenantId, PartyId viewer, PartyId profileOwner) {
        Objects.requireNonNull(tenantId, "tenantId cannot be null");
        Objects.requireNonNull(viewer, "viewer cannot be null");
        Objects.requireNonNull(profileOwner, "profileOwner cannot be null");
        return Uni.createFrom().item(false);
    }

    /**
     * Batch boundary for a bounded relationship page. Hosts should override
     * this method with one policy-service/database batch operation. The
     * compatibility implementation preserves correctness for existing hosts
     * but performs serial single-profile checks.
     */
    default Uni<Map<PartyId, Boolean>> canViewProfiles(
            TenantId tenantId, PartyId viewer, List<PartyId> profileOwners) {
        Objects.requireNonNull(tenantId, "tenantId cannot be null");
        Objects.requireNonNull(viewer, "viewer cannot be null");
        Objects.requireNonNull(profileOwners, "profileOwners cannot be null");
        List<PartyId> distinct = profileOwners.stream().distinct().toList();
        return Multi.createFrom().iterable(distinct)
                .onItem().transformToUniAndConcatenate(owner ->
                        canViewProfile(tenantId, viewer, owner)
                                .map(visible -> Map.entry(owner, Boolean.TRUE.equals(visible))))
                .collect().asList()
                .map(entries -> entries.stream().collect(Collectors.toUnmodifiableMap(
                        Map.Entry::getKey, Map.Entry::getValue)));
    }
}
