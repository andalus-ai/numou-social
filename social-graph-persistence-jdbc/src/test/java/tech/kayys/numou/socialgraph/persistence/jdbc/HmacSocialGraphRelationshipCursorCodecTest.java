package tech.kayys.numou.socialgraph.persistence.jdbc;

import org.junit.jupiter.api.Test;
import tech.kayys.numou.ecosystem.domain.party.PartyId;
import tech.kayys.numou.foundation.domain.tenant.TenantId;
import tech.kayys.numou.socialgraph.spi.SocialGraphRelationshipCursorPosition;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class HmacSocialGraphRelationshipCursorCodecTest {
    private static final byte[] SECRET =
            "unit-test-only-social-graph-cursor-secret-32-bytes".getBytes(StandardCharsets.UTF_8);

    @Test
    void roundTripsVersionedTenantOwnerDirectionAndPosition() {
        var codec = new HmacSocialGraphRelationshipCursorCodec(SECRET);
        var tenant = TenantId.generate();
        var owner = PartyId.generate();
        var position = new SocialGraphRelationshipCursorPosition(
                Instant.parse("2026-11-10T10:00:00Z"), UUID.randomUUID());

        String token = codec.encode(tenant, owner, true, position);

        assertThat(codec.decode(token, tenant, owner, true)).isEqualTo(position);
        assertThatThrownBy(() -> codec.decode(token, tenant, owner, false))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> codec.decode(token, TenantId.generate(), owner, true))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> codec.decode(token, tenant, PartyId.generate(), true))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsTamperingMalformedAndOversizedTokens() {
        var codec = new HmacSocialGraphRelationshipCursorCodec(SECRET);
        var tenant = TenantId.generate();
        var owner = PartyId.generate();
        String token = codec.encode(tenant, owner, false, new SocialGraphRelationshipCursorPosition(
                Instant.parse("2026-11-10T10:00:00Z"), UUID.randomUUID()));
        String tampered = token.substring(0, token.length() - 1) + (token.endsWith("A") ? "B" : "A");

        assertThatThrownBy(() -> codec.decode(tampered, tenant, owner, false))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> codec.decode("not-a-cursor", tenant, owner, false))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> codec.decode("x".repeat(2049), tenant, owner, false))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsMissingOrWeakSecrets() {
        assertThatThrownBy(() -> new HmacSocialGraphRelationshipCursorCodec(new byte[31]))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void tokensAreNotPortableAcrossKeyRotation() {
        var tenant = TenantId.generate();
        var owner = PartyId.generate();
        var position = new SocialGraphRelationshipCursorPosition(
                Instant.parse("2026-11-10T10:00:00Z"), UUID.randomUUID());
        var firstKey = new HmacSocialGraphRelationshipCursorCodec(SECRET);
        var rotatedKey = new HmacSocialGraphRelationshipCursorCodec(
                "different-test-only-secret-material-at-least-32".getBytes(StandardCharsets.UTF_8));
        String token = firstKey.encode(tenant, owner, true, position);

        assertThatThrownBy(() -> rotatedKey.decode(token, tenant, owner, true))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
