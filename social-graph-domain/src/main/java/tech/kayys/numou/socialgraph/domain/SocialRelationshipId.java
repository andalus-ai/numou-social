package tech.kayys.numou.socialgraph.domain;
import java.util.Objects;
import java.util.UUID;
/** Stable identifier for one tenant-scoped, directed Party-to-Party relationship edge. */
public record SocialRelationshipId(UUID value) {
 public SocialRelationshipId { Objects.requireNonNull(value, "value cannot be null"); }
 public static SocialRelationshipId generate() { return new SocialRelationshipId(UUID.randomUUID()); }
 public static SocialRelationshipId of(UUID value) { return new SocialRelationshipId(value); }
 @Override public String toString() { return value.toString(); }
}