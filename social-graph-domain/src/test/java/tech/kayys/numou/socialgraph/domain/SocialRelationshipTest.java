package tech.kayys.numou.socialgraph.domain;

import org.junit.jupiter.api.Test;
import tech.kayys.numou.ecosystem.domain.party.PartyId;
import tech.kayys.numou.foundation.domain.tenant.TenantId;

import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SocialRelationshipTest {
    private static final Instant CREATED = Instant.parse("2026-12-01T00:00:00Z");
    private static final Instant LATER = CREATED.plusSeconds(60);

    private final TenantId tenant = TenantId.generate();
    private final PartyId source = PartyId.generate();
    private final PartyId target = PartyId.generate();

    @Test
    void createsAnActiveDirectedRelationshipWithExplicitTypeAndValidity() {
        SocialRelationship edge = create(SocialRelationshipType.FOLLOW, source, target,
                CREATED, LATER, null, Map.of("origin", "directory"));

        assertThat(edge.type()).isEqualTo(SocialRelationshipType.FOLLOW);
        assertThat(edge.sourcePartyId()).isEqualTo(source);
        assertThat(edge.targetPartyId()).isEqualTo(target);
        assertThat(edge.status()).isEqualTo(SocialRelationshipStatus.ACTIVE);
        assertThat(edge.version()).isZero();
        assertThat(edge.isEffectiveAt(CREATED)).isFalse();
        assertThat(edge.isEffectiveAt(LATER)).isTrue();
        assertThat(edge.provenance()).isEqualTo("domain-test");
        assertThat(edge.metadata()).containsEntry("origin", "directory");
    }

    @Test
    void followBlockAndMuteAreDistinctDirectedRelationshipTypes() {
        assertThat(create(SocialRelationshipType.FOLLOW, source, target, CREATED, CREATED, null, Map.of()).type())
                .isEqualTo(SocialRelationshipType.FOLLOW);
        assertThat(create(SocialRelationshipType.BLOCK, source, target, CREATED, CREATED, null, Map.of()).type())
                .isEqualTo(SocialRelationshipType.BLOCK);
        assertThat(create(SocialRelationshipType.MUTE, source, target, CREATED, CREATED, null, Map.of()).type())
                .isEqualTo(SocialRelationshipType.MUTE);
    }

    @Test
    void scheduledAndExpiredEdgesRespectHalfOpenValidityWindow() {
        SocialRelationship edge = create(SocialRelationshipType.FOLLOW, source, target,
                CREATED, LATER, LATER.plusSeconds(60), Map.of());

        assertThat(edge.isEffectiveAt(CREATED)).isFalse();
        assertThat(edge.isEffectiveAt(LATER)).isTrue();
        assertThat(edge.isEffectiveAt(LATER.plusSeconds(60))).isFalse();
    }

    @Test
    void onlySourcePartyCanRemoveAnActiveDirectedEdge() {
        SocialRelationship edge = create(SocialRelationshipType.FOLLOW, source, target,
                CREATED, CREATED, null, Map.of());

        assertThatThrownBy(() -> edge.remove(target, LATER))
                .isInstanceOf(IllegalArgumentException.class);

        SocialRelationship removed = edge.remove(source, LATER);
        assertThat(removed.status()).isEqualTo(SocialRelationshipStatus.REMOVED);
        assertThat(removed.removedAt()).isEqualTo(LATER);
        assertThat(removed.updatedAt()).isEqualTo(LATER);
        assertThat(removed.version()).isEqualTo(1);
        assertThat(removed.isEffectiveAt(LATER)).isFalse();
        assertThat(edge.status()).isEqualTo(SocialRelationshipStatus.ACTIVE);
    }

    @Test
    void rejectsRepeatedRemovalAndBackwardsTransitionTime() {
        SocialRelationship edge = create(SocialRelationshipType.FOLLOW, source, target,
                CREATED, CREATED, null, Map.of());

        assertThatThrownBy(() -> edge.remove(source, CREATED.minusSeconds(1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> edge.remove(source, LATER).remove(source, LATER.plusSeconds(1)))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void rejectsSelfRelationshipsAndInvalidValidityRanges() {
        assertThatThrownBy(() -> create(SocialRelationshipType.FOLLOW, source, source,
                CREATED, CREATED, null, Map.of()))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> create(SocialRelationshipType.FOLLOW, source, target,
                CREATED, LATER, LATER, Map.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void metadataIsDefensivelyCopiedAndImmutable() {
        Map<String, String> metadata = new java.util.HashMap<>();
        metadata.put("source", "import");
        SocialRelationship edge = create(SocialRelationshipType.MUTE, source, target,
                CREATED, CREATED, null, metadata);
        metadata.put("source", "mutated");

        assertThat(edge.metadata()).containsEntry("source", "import");
        assertThatThrownBy(() -> edge.metadata().put("new", "value"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    private SocialRelationship create(
            SocialRelationshipType type,
            PartyId from,
            PartyId to,
            Instant createdAt,
            Instant validFrom,
            Instant validUntil,
            Map<String, String> metadata) {
        return SocialRelationship.create(
                SocialRelationshipId.generate(), tenant, type, from, to,
                createdAt, validFrom, validUntil, "domain-test", metadata);
    }
}
