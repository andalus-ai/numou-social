package tech.kayys.numou.socialgraph.spi;
import tech.kayys.numou.foundation.domain.tenant.TenantId; import tech.kayys.numou.ecosystem.domain.party.PartyId; import tech.kayys.numou.socialgraph.domain.*; import java.util.Optional;
/** Transaction-bound operations; implementations must share one physical transaction. */
public interface SocialGraphTransaction {
 Optional<SocialConnection> findConnection(TenantId tenantId,SocialConnectionId id); Optional<SocialConnection> findOpenConnection(TenantId tenantId,PartyId first,PartyId second); void insertConnection(SocialConnection connection); void updateConnection(SocialConnection connection,int expectedVersion);
 Optional<SocialRelationship> findRelationship(TenantId tenantId,PartyId source,PartyId target); void insertRelationship(SocialRelationship relationship); void updateRelationship(SocialRelationship relationship,int expectedVersion);
 Optional<SocialGraphIdempotencyRecord> findIdempotency(TenantId tenantId,String key); void saveIdempotency(SocialGraphIdempotencyRecord record);
 Optional<SocialRelationshipIdempotencyRecord> findRelationshipIdempotency(TenantId tenantId,String key); void saveRelationshipIdempotency(SocialRelationshipIdempotencyRecord record);
 void appendOutbox(SocialGraphOutboxEvent event); void appendRelationshipOutbox(SocialRelationshipOutboxEvent event); void appendAudit(SocialGraphAuditRecord record); void appendRelationshipAudit(SocialRelationshipAuditRecord record);
}