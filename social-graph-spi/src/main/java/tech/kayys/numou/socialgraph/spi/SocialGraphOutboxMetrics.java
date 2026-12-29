package tech.kayys.numou.socialgraph.spi;

import java.time.Duration;

/**
 * Optional, transport-neutral observations for one dispatcher pass.
 *
 * <p>Implementations should export bounded-cardinality counters and duration
 * measurements. Do not attach tenant IDs, event IDs, aggregate IDs, payloads,
 * or exception messages as metric labels.
 */
public interface SocialGraphOutboxMetrics {
    void dispatchCompleted(int claimed, int published, int deferredOrDeadLettered,
            int leaseLost, Duration elapsed);

    void dispatchFailed(Duration elapsed);

    static SocialGraphOutboxMetrics noop() {
        return new SocialGraphOutboxMetrics() {
            @Override
            public void dispatchCompleted(int claimed, int published, int deferredOrDeadLettered,
                    int leaseLost, Duration elapsed) {
                // Intentionally empty.
            }

            @Override
            public void dispatchFailed(Duration elapsed) {
                // Intentionally empty.
            }
        };
    }
}
