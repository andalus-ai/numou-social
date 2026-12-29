package tech.kayys.numou.socialgraph.runtime.quarkus;

import io.quarkus.scheduler.Scheduled;
import io.smallrye.mutiny.Uni;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import tech.kayys.numou.socialgraph.application.SocialGraphOutboxDispatchPolicy;
import tech.kayys.numou.socialgraph.application.SocialGraphOutboxDispatcher;

import java.time.Clock;

/**
 * Optional Quarkus scheduler adapter for the Social Graph outbox dispatcher.
 *
 * <p>The host supplies CDI beans for the dispatcher, policy and UTC clock.
 * Scheduling is disabled unless the host configures the interval property.
 */
@ApplicationScoped
public class SocialGraphOutboxScheduledJob {
    private final SocialGraphOutboxDispatcher dispatcher;
    private final SocialGraphOutboxDispatchPolicy policy;
    private final Clock clock;

    @Inject
    public SocialGraphOutboxScheduledJob(
            SocialGraphOutboxDispatcher dispatcher,
            SocialGraphOutboxDispatchPolicy policy,
            Clock clock) {
        this.dispatcher = dispatcher;
        this.policy = policy;
        this.clock = clock;
    }

    /**
     * Return the reactive pipeline to the scheduler so it can track completion
     * and skip overlapping invocations instead of blocking a scheduler thread.
     */
    @Scheduled(
            every = "{numou.social-graph.outbox.scheduler.interval:off}",
            concurrentExecution = Scheduled.ConcurrentExecution.SKIP)
    public Uni<Void> dispatchDueEvents() {
        return dispatcher.dispatchBatch(clock.instant(), policy).replaceWithVoid();
    }
}
