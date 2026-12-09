package tech.kayys.numou.socialgraph.domain;
import tech.kayys.numou.ecosystem.domain.party.PartyId;
import tech.kayys.numou.foundation.domain.tenant.TenantId;
import java.time.Instant;
import java.util.Objects;
/** Immutable directed social edge. Follow, block and mute are independent dimensions. */
public final class SocialRelationship {
 private final SocialRelationshipId id; private final TenantId tenantId;
 private final PartyId sourcePartyId; private final PartyId targetPartyId;
 private final boolean following, blocked, muted;
 private final Instant createdAt, updatedAt; private final int version;
 private SocialRelationship(SocialRelationshipId id,TenantId tenantId,PartyId source,PartyId target,
 boolean following,boolean blocked,boolean muted,Instant createdAt,Instant updatedAt,int version) {
  this.id=Objects.requireNonNull(id,"id cannot be null"); this.tenantId=Objects.requireNonNull(tenantId,"tenantId cannot be null");
  this.sourcePartyId=Objects.requireNonNull(source,"sourcePartyId cannot be null"); this.targetPartyId=Objects.requireNonNull(target,"targetPartyId cannot be null");
  this.createdAt=Objects.requireNonNull(createdAt,"createdAt cannot be null"); this.updatedAt=Objects.requireNonNull(updatedAt,"updatedAt cannot be null");
  if(source.equals(target)) throw new IllegalArgumentException("A Party cannot create a relationship with itself");
  if(updatedAt.isBefore(createdAt)) throw new IllegalArgumentException("updatedAt precedes createdAt");
  if(version<0) throw new IllegalArgumentException("version cannot be negative");
  this.following=following; this.blocked=blocked; this.muted=muted; this.version=version;
 }
 public static SocialRelationship create(SocialRelationshipId id,TenantId tenant,PartyId source,PartyId target,Instant now) {
  return new SocialRelationship(id,tenant,source,target,false,false,false,now,now,0);
 }
 public static SocialRelationship rehydrate(SocialRelationshipId id,TenantId tenant,PartyId source,PartyId target,
 boolean following,boolean blocked,boolean muted,Instant created,Instant updated,int version) {
  return new SocialRelationship(id,tenant,source,target,following,blocked,muted,created,updated,version);
 }
 public SocialRelationship follow(Instant now){return change(true,blocked,muted,now);}
 public SocialRelationship unfollow(Instant now){return change(false,blocked,muted,now);}
 public SocialRelationship block(Instant now){return change(following,true,muted,now);}
 public SocialRelationship unblock(Instant now){return change(following,false,muted,now);}
 public SocialRelationship mute(Instant now){return change(following,blocked,true,now);}
 public SocialRelationship unmute(Instant now){return change(following,blocked,false,now);}
 private SocialRelationship change(boolean nextFollowing,boolean nextBlocked,boolean nextMuted,Instant now) {
  Objects.requireNonNull(now,"now cannot be null");
  if(now.isBefore(updatedAt)) throw new IllegalArgumentException("Relationship transition time cannot move backwards");
  if(following==nextFollowing && blocked==nextBlocked && muted==nextMuted) return this;
  return new SocialRelationship(id,tenantId,sourcePartyId,targetPartyId,nextFollowing,nextBlocked,nextMuted,createdAt,now,version+1);
 }
 /** A block in either direction suppresses the pair's effective follow edge. */
 public boolean isEffectivelyFollowing(SocialRelationship reverse) { requireSamePair(reverse); return following && !blocked && !reverse.blocked; }
 public boolean isBlockedWith(SocialRelationship reverse) { requireSamePair(reverse); return blocked || reverse.blocked; }
 private void requireSamePair(SocialRelationship other) {
  Objects.requireNonNull(other,"reverseDirection cannot be null");
  if(!tenantId.equals(other.tenantId)||!sourcePartyId.equals(other.targetPartyId)||!targetPartyId.equals(other.sourcePartyId))
   throw new IllegalArgumentException("Relationship does not represent the reverse direction in the same tenant");
 }
 public SocialRelationshipId id(){return id;} public TenantId tenantId(){return tenantId;}
 public PartyId sourcePartyId(){return sourcePartyId;} public PartyId targetPartyId(){return targetPartyId;}
 public boolean following(){return following;} public boolean blocked(){return blocked;} public boolean muted(){return muted;}
 public Instant createdAt(){return createdAt;} public Instant updatedAt(){return updatedAt;} public int version(){return version;}
}