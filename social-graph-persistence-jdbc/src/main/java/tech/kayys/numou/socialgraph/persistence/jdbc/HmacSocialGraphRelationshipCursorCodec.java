package tech.kayys.numou.socialgraph.persistence.jdbc;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import tech.kayys.numou.ecosystem.domain.party.PartyId;
import tech.kayys.numou.foundation.domain.tenant.TenantId;
import tech.kayys.numou.socialgraph.spi.SocialGraphRelationshipCursorCodec;
import tech.kayys.numou.socialgraph.spi.SocialGraphRelationshipCursorPosition;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;
import java.util.Objects;
import java.util.UUID;

/** HMAC-SHA-256 cursor codec backed by a host-managed, stable secret. */
@ApplicationScoped
public final class HmacSocialGraphRelationshipCursorCodec implements SocialGraphRelationshipCursorCodec {
    public static final String SECRET_PROPERTY = "numou.social-graph.cursor.hmac-secret";
    private static final int MINIMUM_SECRET_BYTES = 32;
    private static final int MAX_TOKEN_LENGTH = 2048;
    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder DECODER = Base64.getUrlDecoder();

    private final byte[] secret;

    @Inject
    public HmacSocialGraphRelationshipCursorCodec(
            @ConfigProperty(name = SECRET_PROPERTY, defaultValue = "") String configuredSecret) {
        this(configuredSecret == null ? null : configuredSecret.getBytes(StandardCharsets.UTF_8));
    }

    HmacSocialGraphRelationshipCursorCodec(byte[] configuredSecret) {
        if (configuredSecret == null || configuredSecret.length < MINIMUM_SECRET_BYTES) {
            throw new IllegalStateException(SECRET_PROPERTY
                    + " must be configured with at least 32 UTF-8 bytes; use a secret manager");
        }
        this.secret = configuredSecret.clone();
    }

    @Override
    public String encode(TenantId tenantId, PartyId owner, boolean outgoing,
                         SocialGraphRelationshipCursorPosition position) {
        Objects.requireNonNull(tenantId, "tenantId cannot be null");
        Objects.requireNonNull(owner, "owner cannot be null");
        Objects.requireNonNull(position, "position cannot be null");
        String payload = String.join("|", "1", tenantId.value().toString(), owner.value().toString(),
                outgoing ? "OUT" : "IN", position.createdAt().toString(),
                position.relationshipId().toString());
        byte[] payloadBytes = payload.getBytes(StandardCharsets.UTF_8);
        return ENCODER.encodeToString(payloadBytes) + "." + ENCODER.encodeToString(mac(payloadBytes));
    }

    @Override
    public SocialGraphRelationshipCursorPosition decode(String token, TenantId tenantId,
                                                          PartyId owner, boolean outgoing) {
        Objects.requireNonNull(tenantId, "tenantId cannot be null");
        Objects.requireNonNull(owner, "owner cannot be null");
        if (token == null || token.isBlank() || token.length() > MAX_TOKEN_LENGTH) {
            throw invalidCursor();
        }
        try {
            String[] segments = token.split("\\.", -1);
            if (segments.length != 2 || segments[0].isEmpty() || segments[1].isEmpty()) {
                throw invalidCursor();
            }
            byte[] payload = DECODER.decode(segments[0]);
            byte[] suppliedMac = DECODER.decode(segments[1]);
            if (!ENCODER.encodeToString(payload).equals(segments[0])
                    || !ENCODER.encodeToString(suppliedMac).equals(segments[1])
                    || !MessageDigest.isEqual(mac(payload), suppliedMac)) {
                throw invalidCursor();
            }
            String raw = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(payload)).toString();
            String[] fields = raw.split("\\|", -1);
            if (fields.length != 6 || !fields[0].equals("1")
                    || !UUID.fromString(fields[1]).equals(tenantId.value())
                    || !UUID.fromString(fields[2]).equals(owner.value())
                    || !fields[3].equals(outgoing ? "OUT" : "IN")) {
                throw invalidCursor();
            }
            return new SocialGraphRelationshipCursorPosition(
                    Instant.parse(fields[4]), UUID.fromString(fields[5]));
        } catch (IllegalArgumentException | CharacterCodingException failure) {
            throw invalidCursor();
        }
    }

    private byte[] mac(byte[] payload) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            return mac.doFinal(payload);
        } catch (GeneralSecurityException impossible) {
            throw new IllegalStateException("HmacSHA256 is unavailable", impossible);
        }
    }

    private static IllegalArgumentException invalidCursor() {
        return new IllegalArgumentException("Invalid relationship cursor");
    }
}
