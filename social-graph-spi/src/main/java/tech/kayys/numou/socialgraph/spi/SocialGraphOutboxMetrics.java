package tech.kayys.numou.socialgraph.spi;

import tech.kayys.numou.socialgraph.application.SocialGraphOutboxDispatchResult;

import java.time.Duration;

/**
 * Optional, transport-neutral observations for one dispatcher pass.
 *
 * <p>Implementations should export bounded-cardinality counters and duration
 * measurements. Do not attach tenant IDs, event IDs, aggregate IDs, payloads,
 * or exception messages as metric labels.
 */
public interface SocialGraphOutboxMetrics {
    void dispatchCompleted(SocialGraphOutboxDispatchResult result, Duration elapsed);

    void dispatchFailed(Duration elapsed);

    static SocialGraphOutboxMetrics noop() {
        return NoopSocialGraphOutboxMetrics.INSTANCE;
    }
}
