package tech.kayys.numou.socialgraph.spi;

import tech.kayys.numou.foundation.domain.tenant.TenantId;
import tech.kayys.numou.ecosystem.domain.party.PartyId;
import tech.kayys.numou.socialgraph.domain.SocialConnection;
import tech.kayys.numou.socialgraph.domain.SocialConnectionId;
<<<<<<< HEAD
import tech.kayys.numou.socialgraph.domain.SocialRelationship;
import tech.kayys.numou.socialgraph.domain.SocialRelationshipId;
import tech.kayys.numou.socialgraph.domain.SocialRelationshipType;
=======
>>>>>>> 1887bd3df925414c1c798bc141daeec82a2d2444

import java.util.Optional;

/** Transaction-bound operations; implementations must share one physical transaction. */
public interface SocialGraphTransaction {
<<<<<<< HEAD
    Optional<SocialRelationship> findRelationship(TenantId tenantId, SocialRelationshipId id);
    Optional<SocialRelationship> findActiveRelationship(
            TenantId tenantId, SocialRelationshipType type, PartyId source, PartyId target);
    void insertRelationship(SocialRelationship relationship);
    void updateRelationship(SocialRelationship relationship, int expectedVersion);

=======
>>>>>>> 1887bd3df925414c1c798bc141daeec82a2d2444
    Optional<SocialConnection> findConnection(TenantId tenantId, SocialConnectionId id);
    Optional<SocialConnection> findOpenConnection(TenantId tenantId, PartyId first, PartyId second);
    void insertConnection(SocialConnection connection);
    void updateConnection(SocialConnection connection, int expectedVersion);
<<<<<<< HEAD
    Optional<SocialRelationshipIdempotencyRecord> findRelationshipIdempotency(TenantId tenantId, String key);
    void saveRelationshipIdempotency(SocialRelationshipIdempotencyRecord record);
    void appendRelationshipAudit(SocialRelationshipAuditRecord record);
=======
>>>>>>> 1887bd3df925414c1c798bc141daeec82a2d2444
    Optional<SocialGraphIdempotencyRecord> findIdempotency(TenantId tenantId, String key);
    void saveIdempotency(SocialGraphIdempotencyRecord record);
    void appendOutbox(SocialGraphOutboxEvent event);
    void appendAudit(SocialGraphAuditRecord record);
}
