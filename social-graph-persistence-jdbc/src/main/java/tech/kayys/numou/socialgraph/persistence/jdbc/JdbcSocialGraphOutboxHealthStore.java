package tech.kayys.numou.socialgraph.persistence.jdbc;

import io.smallrye.mutiny.Uni;
import io.smallrye.mutiny.infrastructure.Infrastructure;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import tech.kayys.numou.socialgraph.spi.SocialGraphOutboxHealthSnapshot;
import tech.kayys.numou.socialgraph.spi.SocialGraphOutboxHealthStore;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Objects;

/** PostgreSQL aggregate query for payload-free outbox operational health. */
@ApplicationScoped
public class JdbcSocialGraphOutboxHealthStore implements SocialGraphOutboxHealthStore {
    private static final String SNAPSHOT_SQL = """
            SELECT
                COUNT(*) FILTER (
                    WHERE published_at IS NULL AND dead_lettered_at IS NULL
                      AND available_at <= ? AND (leased_until IS NULL OR leased_until <= ?)
                ) AS due_count,
                COUNT(*) FILTER (
                    WHERE published_at IS NULL AND dead_lettered_at IS NULL
                      AND leased_until > ?
                ) AS leased_count,
                COUNT(*) FILTER (
                    WHERE published_at IS NULL AND dead_lettered_at IS NULL
                      AND leased_until IS NOT NULL AND leased_until <= ?
                ) AS expired_lease_count,
                COUNT(*) FILTER (
                    WHERE published_at IS NULL AND dead_lettered_at IS NOT NULL
                ) AS dead_letter_count,
                MIN(created_at) FILTER (WHERE published_at IS NULL) AS oldest_unpublished_at
            FROM sg_outbox
            """;

    private final DataSource dataSource;

    @Inject
    public JdbcSocialGraphOutboxHealthStore(DataSource dataSource) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource cannot be null");
    }

    @Override
    public Uni<SocialGraphOutboxHealthSnapshot> snapshot(Instant sampledAt) {
        Objects.requireNonNull(sampledAt, "sampledAt cannot be null");
        return Uni.createFrom().item(() -> loadSnapshot(sampledAt))
                .runSubscriptionOn(Infrastructure.getDefaultWorkerPool());
    }

    private SocialGraphOutboxHealthSnapshot loadSnapshot(Instant sampledAt) {
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(SNAPSHOT_SQL)) {
            Timestamp now = Timestamp.from(sampledAt);
            statement.setTimestamp(1, now);
            statement.setTimestamp(2, now);
            statement.setTimestamp(3, now);
            statement.setTimestamp(4, now);
            try (ResultSet result = statement.executeQuery()) {
                if (!result.next()) {
                    throw new IllegalStateException("Outbox health aggregate returned no row");
                }
                Timestamp oldest = result.getTimestamp("oldest_unpublished_at");
                return new SocialGraphOutboxHealthSnapshot(
                        result.getLong("due_count"),
                        result.getLong("leased_count"),
                        result.getLong("expired_lease_count"),
                        result.getLong("dead_letter_count"),
                        oldest == null ? null : oldest.toInstant(),
                        sampledAt);
            }
        } catch (SQLException failure) {
            throw new IllegalStateException("Unable to read Social Graph outbox health", failure);
        }
    }
}
