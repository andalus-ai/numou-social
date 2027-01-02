package tech.kayys.numou.socialgraph.persistence.neo4j;

import org.junit.jupiter.api.Test;
import org.neo4j.driver.AuthTokens;
import org.neo4j.driver.Driver;
import org.neo4j.driver.GraphDatabase;
import org.neo4j.driver.Session;
import org.testcontainers.containers.Neo4jContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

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

    @Test
    void concurrentReverseAndForwardConnectionRequestsResolveToOneCanonicalPair() throws Exception {
        String tenantId = "tenant-concurrency-" + UUID.randomUUID();
        String partyA = "party-a";
        String partyB = "party-b";
        String leftPartyId = canonicalLeft(partyA, partyB);
        String rightPartyId = canonicalRight(partyA, partyB);

        try (Driver driver = driver();
             ExecutorService executor = Executors.newFixedThreadPool(requestCount)) {
            try (Session setup = driver.session()) {
                installConstraints(setup);
            }

            int requestCount = 24;
            CountDownLatch ready = new CountDownLatch(requestCount);
            CountDownLatch start = new CountDownLatch(1);
            List<Future<String>> results = new ArrayList<>();

            for (int i = 0; i < requestCount; i++) {
                final boolean reverse = (i % 2) == 1;
                results.add(executor.submit(() -> {
                    ready.countDown();
                    if (!start.await(10, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("Timed out waiting for concurrency barrier");
                    }
                    String requestedLeft = reverse
                            ? canonicalLeft(partyB, partyA) : canonicalLeft(partyA, partyB);
                    String requestedRight = reverse
                            ? canonicalRight(partyB, partyA) : canonicalRight(partyA, partyB);
                    try (Session session = driver.session()) {
                        return session.executeWrite(tx -> tx.run("""
                                MERGE (pair:SocialConnectionPair {
                                    tenantId: $tenantId,
                                    leftPartyId: $leftPartyId,
                                    rightPartyId: $rightPartyId
                                })
                                ON CREATE SET pair.pairId = $pairId
                                RETURN pair.pairId AS pairId
                                """, org.neo4j.driver.Values.parameters(
                                "tenantId", tenantId,
                                "leftPartyId", requestedLeft,
                                "rightPartyId", requestedRight,
                                "pairId", tenantId + ":" + leftPartyId + ":" + rightPartyId))
                                .single().get("pairId").asString());
                    }
                }));
            }

            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();

            List<String> pairIds = new ArrayList<>();
            for (Future<String> result : results) {
                pairIds.add(result.get(30, TimeUnit.SECONDS));
            }

            assertThat(pairIds).hasSize(requestCount)
                    .containsOnly(tenantId + ":" + leftPartyId + ":" + rightPartyId);

            try (Session verify = driver.session()) {
                long pairCount = verify.run("""
                        MATCH (pair:SocialConnectionPair {tenantId: $tenantId})
                        RETURN count(pair) AS count
                        """, org.neo4j.driver.Values.parameters("tenantId", tenantId))
                        .single().get("count").asLong();
                assertThat(pairCount).isEqualTo(1);
            }
        }
    }

    @Test
    void concurrentAcceptAndCancelAllowOnlyOneTransitionFromExpectedVersion() throws Exception {
        String tenantId = "tenant-lifecycle-" + UUID.randomUUID();
        String connectionId = "connection-" + UUID.randomUUID();

        try (Driver driver = driver();
             ExecutorService executor = Executors.newFixedThreadPool(2);
             Session setup = driver.session()) {
            installConstraints(setup);
            setup.run("""
                    CREATE CONSTRAINT social_connection_request_tenant_identity IF NOT EXISTS
                    FOR (request:SocialConnectionRequest)
                    REQUIRE (request.tenantId, request.connectionId) IS UNIQUE
                    """).consume();
            setup.run("""
                    CREATE (:SocialConnectionRequest {
                        tenantId: $tenantId,
                        connectionId: $connectionId,
                        requesterPartyId: 'requester',
                        recipientPartyId: 'recipient',
                        status: 'PENDING',
                        version: 0
                    })
                    """, org.neo4j.driver.Values.parameters(
                    "tenantId", tenantId, "connectionId", connectionId)).consume();

            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch start = new CountDownLatch(1);
            Future<Boolean> accept = executor.submit(() -> transition(
                    driver, tenantId, connectionId, "ACTIVE", ready, start));
            Future<Boolean> cancel = executor.submit(() -> transition(
                    driver, tenantId, connectionId, "CANCELLED", ready, start));

            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();

            boolean acceptWon = accept.get(30, TimeUnit.SECONDS);
            boolean cancelWon = cancel.get(30, TimeUnit.SECONDS);
            assertThat(List.of(acceptWon, cancelWon)).containsExactlyInAnyOrder(true, false);

            try (Session verify = driver.session()) {
                var state = verify.run("""
                        MATCH (request:SocialConnectionRequest {
                            tenantId: $tenantId, connectionId: $connectionId
                        })
                        RETURN request.status AS status, request.version AS version
                        """, org.neo4j.driver.Values.parameters(
                        "tenantId", tenantId, "connectionId", connectionId)).single();
                assertThat(state.get("status").asString())
                        .isIn("ACTIVE", "CANCELLED");
                assertThat(state.get("version").asInt()).isEqualTo(1);
            }
        }
    }

    private static boolean transition(Driver driver, String tenantId, String connectionId,
            String targetStatus, CountDownLatch ready, CountDownLatch start) throws Exception {
        ready.countDown();
        if (!start.await(10, TimeUnit.SECONDS)) {
            throw new IllegalStateException("Timed out waiting for lifecycle concurrency barrier");
        }
        try (Session session = driver.session()) {
            return session.executeWrite(tx -> tx.run("""
                    MATCH (request:SocialConnectionRequest {
                        tenantId: $tenantId, connectionId: $connectionId
                    })
                    // Acquire the node write lock before evaluating the expected state/version.
                    SET request.__commandLock = randomUUID()
                    WITH request
                    WITH request,
                         request.status = 'PENDING' AND request.version = 0 AS canTransition
                    FOREACH (ignored IN CASE WHEN canTransition THEN [1] ELSE [] END |
                        SET request.status = $targetStatus,
                            request.version = request.version + 1
                    )
                    REMOVE request.__commandLock
                    RETURN canTransition AS transitioned
                    """, org.neo4j.driver.Values.parameters(
                    "tenantId", tenantId,
                    "connectionId", connectionId,
                    "targetStatus", targetStatus))
                    .single().get("transitioned").asBoolean());
        }
    }

    private static String canonicalLeft(String first, String second) {
        return first.compareTo(second) <= 0 ? first : second;
    }

    private static String canonicalRight(String first, String second) {
        return first.compareTo(second) <= 0 ? second : first;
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
        session.run("""
                CREATE CONSTRAINT social_connection_pair_tenant_identity IF NOT EXISTS
                FOR (pair:SocialConnectionPair)
                REQUIRE (pair.tenantId, pair.leftPartyId, pair.rightPartyId) IS UNIQUE
                """).consume();
    }

    private static Driver driver() {
        return GraphDatabase.driver(
                NEO4J.getBoltUrl(),
                AuthTokens.basic("neo4j", TEST_PASSWORD));
    }
}
