package tech.kayys.numou.socialgraph.persistence.jdbc;

import org.junit.jupiter.api.Test;
import tech.kayys.numou.ecosystem.domain.party.PartyId;
import tech.kayys.numou.foundation.domain.tenant.TenantId;
import tech.kayys.numou.socialgraph.spi.SocialGraphRelationshipCursorPosition;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class HmacSocialGraphRelationshipCursorCodecTest {
    private static final byte[] OLD_SECRET =
            "unit-test-only-social-graph-cursor-secret-32-bytes".getBytes(StandardCharsets.UTF_8);
    private static final byte[] NEW_SECRET =
            "rotated-test-only-social-graph-cursor-secret-32-bytes".getBytes(StandardCharsets.UTF_8);

    @Test
    void issuesVersionTwoCursorAndBindsTenantOwnerAndDirection() {
        var codec = codec("key-2", ring("key-1", OLD_SECRET, "key-2", NEW_SECRET), "");
        var tenant = TenantId.generate();
        var owner = PartyId.generate();
        var position = position();

        String token = codec.encode(tenant, owner, true, position);

        assertThat(codec.decode(token, tenant, owner, true)).isEqualTo(position);
        assertThatThrownBy(() -> codec.decode(token, tenant, owner, false)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> codec.decode(token, TenantId.generate(), owner, true)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> codec.decode(token, tenant, PartyId.generate(), true)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void acceptsOldAndNewKeysDuringOverlapAndIssuesOnlyWithActiveKey() {
        var oldWriter = codec("old", ring("old", OLD_SECRET), "");
        var overlapReaderAndWriter = codec("new", ring("old", OLD_SECRET, "new", NEW_SECRET), "");
        var tenant = TenantId.generate();
        var owner = PartyId.generate();
        var oldPosition = position();
        var oldToken = oldWriter.encode(tenant, owner, true, oldPosition);

        assertThat(overlapReaderAndWriter.decode(oldToken, tenant, owner, true)).isEqualTo(oldPosition);
        var newPosition = position();
        String newToken = overlapReaderAndWriter.encode(tenant, owner, true, newPosition);
        assertThat(overlapReaderAndWriter.decode(newToken, tenant, owner, true)).isEqualTo(newPosition);
        assertThatThrownBy(() -> codec("new", ring("new", NEW_SECRET), "")
                .decode(oldToken, tenant, owner, true)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void retainsVersionOneCursorDuringExplicitLegacyCompatibilityWindow() throws Exception {
        var tenant = TenantId.generate();
        var owner = PartyId.generate();
        var position = position();
        String legacyToken = versionOneToken(tenant, owner, false, position, OLD_SECRET);
        var rotating = codec("new", ring("new", NEW_SECRET), new String(OLD_SECRET, StandardCharsets.UTF_8));

        assertThat(rotating.decode(legacyToken, tenant, owner, false)).isEqualTo(position);
        assertThatThrownBy(() -> codec("new", ring("new", NEW_SECRET), "")
                .decode(legacyToken, tenant, owner, false)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsTamperingUnknownKeyMalformedAndOversizedTokens() {
        var codec = codec("new", ring("new", NEW_SECRET), "");
        var tenant = TenantId.generate();
        var owner = PartyId.generate();
        String token = codec.encode(tenant, owner, false, position());
        String tampered = token.substring(0, token.length() - 1) + (token.endsWith("A") ? "B" : "A");

        assertThatThrownBy(() -> codec.decode(tampered, tenant, owner, false)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> codec.decode("not-a-cursor", tenant, owner, false)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> codec.decode("x".repeat(2049), tenant, owner, false)).isInstanceOf(IllegalArgumentException.class);
        String unknownKey = replaceKeyId(token, "missing");
        assertThatThrownBy(() -> codec.decode(unknownKey, tenant, owner, false)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsMissingActiveKeyWeakKeysAndDuplicateIds() {
        assertThatThrownBy(() -> codec("missing", ring("present", NEW_SECRET), "")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> codec("weak", ring("weak", new byte[31]), "")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> codec("dup", ring("dup", NEW_SECRET, "dup", OLD_SECRET), "")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> codec("new", ring("new", NEW_SECRET), "short")).isInstanceOf(IllegalStateException.class);
    }

    private static HmacSocialGraphRelationshipCursorCodec codec(String active, String ring, String legacy) {
        return new HmacSocialGraphRelationshipCursorCodec(active, ring, legacy);
    }

    private static String ring(Object... pairs) {
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < pairs.length; i += 2) {
            if (i > 0) result.append(';');
            result.append(pairs[i]).append('=')
                    .append(Base64.getUrlEncoder().withoutPadding().encodeToString((byte[]) pairs[i + 1]));
        }
        return result.toString();
    }

    private static SocialGraphRelationshipCursorPosition position() {
        return new SocialGraphRelationshipCursorPosition(
                Instant.parse("2026-11-10T10:00:00Z"), UUID.randomUUID());
    }

    private static String versionOneToken(TenantId tenant, PartyId owner, boolean outgoing,
                                          SocialGraphRelationshipCursorPosition position, byte[] secret)
            throws Exception {
        String payload = String.join("|", "1", tenant.value().toString(), owner.value().toString(),
                outgoing ? "OUT" : "IN", position.createdAt().toString(), position.relationshipId().toString());
        byte[] bytes = payload.getBytes(StandardCharsets.UTF_8);
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret, "HmacSHA256"));
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes) + "."
                + Base64.getUrlEncoder().withoutPadding().encodeToString(mac.doFinal(bytes));
    }

    private static String replaceKeyId(String token, String keyId) {
        String[] parts = token.split("\\.", -1);
        String payload = new String(Base64.getUrlDecoder().decode(parts[0]), StandardCharsets.UTF_8);
        String[] fields = payload.split("\\|", -1);
        fields[1] = keyId;
        byte[] changed = String.join("|", fields).getBytes(StandardCharsets.UTF_8);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(changed) + "." + parts[1];
    }
}
