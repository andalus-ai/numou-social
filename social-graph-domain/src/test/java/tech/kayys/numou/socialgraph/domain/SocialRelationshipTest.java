package tech.kayys.numou.socialgraph.domain;
import org.junit.jupiter.api.Test;
import tech.kayys.numou.ecosystem.domain.party.PartyId;
import tech.kayys.numou.foundation.domain.tenant.TenantId;
import java.time.Instant;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
class SocialRelationshipTest {
 private static final Instant T0=Instant.parse("2026-12-01T00:00:00Z"), T1=T0.plusSeconds(1);
 private final TenantId tenant=TenantId.generate(); private final PartyId alice=PartyId.generate(), bob=PartyId.generate();
 @Test void followAndMuteAreIndependentAndIdempotent(){
  SocialRelationship edge=edge(alice,bob).follow(T1).mute(T1);
  assertThat(edge.following()).isTrue(); assertThat(edge.muted()).isTrue(); assertThat(edge.blocked()).isFalse();
  assertThat(edge.version()).isEqualTo(2); assertThat(edge.mute(T1)).isSameAs(edge);
 }
 @Test void blockInEitherDirectionSuppressesEffectiveFollow(){
  SocialRelationship a=edge(alice,bob).follow(T1), b=edge(bob,alice).follow(T1).block(T1);
  assertThat(a.isBlockedWith(b)).isTrue(); assertThat(a.isEffectivelyFollowing(b)).isFalse();
  assertThat(a.isEffectivelyFollowing(b.unblock(T1.plusSeconds(1)))).isTrue();
 }
 @Test void blockPreservesDirectedFollowAndMuteIntent(){
  SocialRelationship edge=edge(alice,bob).follow(T1).mute(T1).block(T1);
  assertThat(edge.following()).isTrue(); assertThat(edge.muted()).isTrue(); assertThat(edge.blocked()).isTrue();
  assertThat(edge.unblock(T1.plusSeconds(1)).following()).isTrue();
 }
 @Test void cannotCreateSelfRelationship(){assertThatThrownBy(()->edge(alice,alice)).isInstanceOf(IllegalArgumentException.class);}
 @Test void pairPolicyRejectsDifferentTenantOrNonReverseEdge(){
  SocialRelationship edge=edge(alice,bob), other=SocialRelationship.create(SocialRelationshipId.generate(),TenantId.generate(),bob,alice,T0);
  assertThatThrownBy(()->edge.isBlockedWith(other)).isInstanceOf(IllegalArgumentException.class);
 }
 @Test void transitionCannotMoveClockBackwards(){assertThatThrownBy(()->edge(alice,bob).follow(T0.minusSeconds(1))).isInstanceOf(IllegalArgumentException.class);}
 private SocialRelationship edge(PartyId a,PartyId b){return SocialRelationship.create(SocialRelationshipId.generate(),tenant,a,b,T0);}
}