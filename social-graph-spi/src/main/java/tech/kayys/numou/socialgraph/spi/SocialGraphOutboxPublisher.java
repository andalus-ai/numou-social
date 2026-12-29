package tech.kayys.numou.socialgraph.spi;

import io.smallrye.mutiny.Uni;

/** Host-provided transport adapter; Social Graph does not depend on Notification or a broker. */
@FunctionalInterface
public interface SocialGraphOutboxPublisher {
    Uni<Void> publish(SocialGraphOutboxEvent event);
}
