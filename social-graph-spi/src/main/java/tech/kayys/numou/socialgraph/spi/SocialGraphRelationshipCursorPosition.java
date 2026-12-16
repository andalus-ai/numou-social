package tech.kayys.numou.socialgraph.spi;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Stable keyset position carried by an authenticated relationship-list cursor. */
public record SocialGraphRelationshipCursorPosition(Instant createdAt, UUID relationshipId) {
    public SocialGraphRelationshipCursorPosition {
        Objects.requireNonNull(createdAt, "createdAt cannot be null");
        Objects.requireNonNull(relationshipId, "relationshipId cannot be null");
    }
}
