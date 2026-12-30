package tech.kayys.numou.socialgraph.spi;

import tech.kayys.numou.ecosystem.domain.party.PartyId;

import java.time.Instant;
import java.util.Objects;

/**
 * A Party actively connected to both endpoints of a mutual-connection query.
 * connectedAt is the later of the two active connection acceptance timestamps.
 */
public record SocialGraphMutualConnection(PartyId partyId, Instant connectedAt) {
    public SocialGraphMutualConnection {
        Objects.requireNonNull(partyId, "partyId cannot be null");
        Objects.requireNonNull(connectedAt, "connectedAt cannot be null");
    }
}
