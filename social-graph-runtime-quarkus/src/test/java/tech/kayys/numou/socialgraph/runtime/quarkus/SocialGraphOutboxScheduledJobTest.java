package tech.kayys.numou.socialgraph.runtime.quarkus;

import io.quarkus.scheduler.Scheduled;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SocialGraphOutboxScheduledJobTest {

    @Test
    void schedulerIsDisabledByDefaultAndSkipsOverlappingInvocations() throws Exception {
        Scheduled scheduled = SocialGraphOutboxScheduledJob.class
                .getMethod("dispatchDueEvents")
                .getAnnotation(Scheduled.class);

        assertThat(scheduled).isNotNull();
        assertThat(scheduled.every())
                .isEqualTo("{numou.social-graph.outbox.scheduler.interval:off}");
        assertThat(scheduled.concurrentExecution())
                .isEqualTo(Scheduled.ConcurrentExecution.SKIP);
    }
}
