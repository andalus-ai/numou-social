package tech.kayys.numou.socialgraph.application;

import tech.kayys.numou.ecosystem.domain.party.PartyId;

import java.time.Instant;
import java.util.Objects;

/** Privacy-filtered mutual-connection preview entry. */
public record SocialGraphMutualConnectionReadEntry(PartyId partyId, Instant connectedAt) {
    public SocialGraphMutualConnectionReadEntry {
        Objects.requireNonNull(partyId, "partyId cannot be null");
        Objects.requireNonNull(connectedAt, "connectedAt cannot be null");
    }
}
