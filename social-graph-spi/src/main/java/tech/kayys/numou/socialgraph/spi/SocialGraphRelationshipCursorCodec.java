package tech.kayys.numou.socialgraph.spi;

import tech.kayys.numou.ecosystem.domain.party.PartyId;
import tech.kayys.numou.foundation.domain.tenant.TenantId;

import java.util.UUID;

/**
 * Authenticates opaque relationship-list cursors. Implementations must use a
 * stable host-managed key shared by every replica serving the same capability.
 */
public interface SocialGraphRelationshipCursorCodec {
    String encode(TenantId tenantId, PartyId owner, boolean outgoing,
                  SocialGraphRelationshipCursorPosition position);

    SocialGraphRelationshipCursorPosition decode(String token, TenantId tenantId,
                                                   PartyId owner, boolean outgoing);
}
