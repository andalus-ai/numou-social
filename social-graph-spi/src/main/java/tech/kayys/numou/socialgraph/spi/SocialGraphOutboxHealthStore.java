package tech.kayys.numou.socialgraph.spi;

import io.smallrye.mutiny.Uni;
import java.time.Instant;

/** Read-only operational health query; implementations must not expose event payloads or tenant identifiers. */
public interface SocialGraphOutboxHealthStore {
    Uni<SocialGraphOutboxHealthSnapshot> snapshot(Instant sampledAt);
}
