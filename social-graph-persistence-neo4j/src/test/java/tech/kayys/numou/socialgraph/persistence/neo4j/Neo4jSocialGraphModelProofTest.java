package tech.kayys.numou.socialgraph.persistence.neo4j;

import org.junit.jupiter.api.Test;
import org.neo4j.driver.AuthTokens;
import org.neo4j.driver.Driver;
import org.neo4j.driver.GraphDatabase;
import org.neo4j.driver.Session;
import org.testcontainers.containers.Neo4jContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers(disabledWithoutDocker = true)
class Neo4jSocialGraphModelProofTest {
    private static final String TEST_PASSWORD = "social-graph-test-password";

    @Container
    private static final Neo4jContainer<?> NEO4J =
            new Neo4jContainer<>("neo4j:5.26-community")
                    .withAdminPassword(TEST_PASSWORD);

    @Test
    void compositeIdentityConstraintsKeepPartyAndRelationshipIdentityTenantScoped() {
        try (Driver driver = driver(); Session session = driver.session()) {
            installConstraints(session);

            session.executeWrite(tx -> {
                tx.run("""
                        MERGE (:SocialParty {tenantId: $tenantId, partyId: $partyId})
                        """, org.neo4j.driver.Values.parameters(
                        "tenantId", "tenant-a", "partyId", "party-1")).consume();
                tx.run("""
                        MERGE (:SocialParty {tenantId: $tenantId, partyId: $partyId})
                        """, org.neo4j.driver.Values.parameters(
                        "tenantId", "tenant-b", "partyId", "party-1")).consume();
                tx.run("""
                        MERGE (:SocialRelationshipIdentity {
                            tenantId: $tenantId, relationshipId: $relationshipId
                        })
                        """, org.neo4j.driver.Values.parameters(
                        "tenantId", "tenant-a", "relationshipId", "relationship-1")).consume();
                tx.run("""
                        MERGE (:SocialRelationshipIdentity {
                            tenantId: $tenantId, relationshipId: $relationshipId
                        })
                        """, org.neo4j.driver.Values.parameters(
                        "tenantId", "tenant-b", "relationshipId", "relationship-1")).consume();
                return null;
            });

            assertThat(session.run("""
                    MATCH (p:SocialParty {partyId: 'party-1'})
                    RETURN count(p) AS count
                    """).single().get("count").asLong()).isEqualTo(2);
            assertThat(session.run("""
                    MATCH (r:SocialRelationshipIdentity {relationshipId: 'relationship-1'})
                    RETURN count(r) AS count
                    """).single().get("count").asLong()).isEqualTo(2);
        }
    }

    @Test
    void relationshipTraversalMustConstrainEveryEndpointAndAggregateToTheSameTenant() {
        try (Driver driver = driver(); Session session = driver.session()) {
            installConstraints(session);
            session.executeWrite(tx -> {
                tx.run("""
                        MERGE (a:SocialParty {tenantId: 'tenant-a', partyId: 'a'})
                        MERGE (b:SocialParty {tenantId: 'tenant-a', partyId: 'b'})
                        MERGE (foreign:SocialParty {tenantId: 'tenant-b', partyId: 'b'})
                        MERGE (r:SocialRelationshipIdentity {
                            tenantId: 'tenant-a', relationshipId: 'r-1'
                        })
                        MERGE (a)-[:SOCIAL_RELATIONSHIP]->(r)
                        MERGE (r)-[:TARGETS]->(b)
                        MERGE (foreign)-[:SOCIAL_RELATIONSHIP]->(r)
                        """).consume();
                return null;
            });

            long tenantA = session.run("""
                    MATCH (source:SocialParty {tenantId: $tenantId, partyId: $sourceId})
                          -[:SOCIAL_RELATIONSHIP]->
                          (relationship:SocialRelationshipIdentity {tenantId: $tenantId})
                          -[:TARGETS]->
                          (target:SocialParty {tenantId: $tenantId})
                    RETURN count(relationship) AS count
                    """, org.neo4j.driver.Values.parameters(
                    "tenantId", "tenant-a", "sourceId", "a")).single().get("count").asLong();

            long tenantB = session.run("""
                    MATCH (source:SocialParty {tenantId: $tenantId, partyId: $sourceId})
                          -[:SOCIAL_RELATIONSHIP]->
                          (relationship:SocialRelationshipIdentity {tenantId: $tenantId})
                          -[:TARGETS]->
                          (target:SocialParty {tenantId: $tenantId})
                    RETURN count(relationship) AS count
                    """, org.neo4j.driver.Values.parameters(
                    "tenantId", "tenant-b", "sourceId", "b")).single().get("count").asLong();

            assertThat(tenantA).isEqualTo(1);
            assertThat(tenantB).isZero();
        }
    }

    private static void installConstraints(Session session) {
        session.run("""
                CREATE CONSTRAINT social_party_tenant_identity IF NOT EXISTS
                FOR (party:SocialParty)
                REQUIRE (party.tenantId, party.partyId) IS UNIQUE
                """).consume();
        session.run("""
                CREATE CONSTRAINT social_relationship_tenant_identity IF NOT EXISTS
                FOR (relationship:SocialRelationshipIdentity)
                REQUIRE (relationship.tenantId, relationship.relationshipId) IS UNIQUE
                """).consume();
    }

    private static Driver driver() {
        return GraphDatabase.driver(
                NEO4J.getBoltUrl(),
                AuthTokens.basic("neo4j", TEST_PASSWORD));
    }
}
