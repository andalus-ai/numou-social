package tech.kayys.numou.socialgraph.spi;

import io.smallrye.mutiny.Uni;
import tech.kayys.numou.foundation.domain.tenant.TenantId;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Tenant-scoped operational recovery port. Hosts must authorize the operator
 * before invoking it and derive operatorSubject from verified security context.
 */
public interface SocialGraphOutboxOperationsStore {
    Uni<List<SocialGraphDeadLetterEvent>> listDeadLetters(TenantId tenantId, int limit);

    /** Requeues a dead-lettered event and appends an immutable operator audit record atomically. */
    Uni<Boolean> redriveDeadLetter(TenantId tenantId, UUID eventId,
            String operatorSubject, String reason, Instant now);
}
