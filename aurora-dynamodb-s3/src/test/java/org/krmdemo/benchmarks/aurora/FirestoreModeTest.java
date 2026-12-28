package org.krmdemo.benchmarks.aurora;

import com.google.auth.oauth2.AccessToken;
import com.google.auth.oauth2.GoogleCredentials;
import com.mongodb.ConnectionString;
import com.mongodb.MongoCredential;
import org.junit.jupiter.api.Test;
import org.krmdemo.benchmarks.aurora.model.AccountInfo;
import org.krmdemo.benchmarks.aurora.model.AuditInfo;
import org.krmdemo.benchmarks.aurora.model.LimitsInfo;
import org.krmdemo.benchmarks.aurora.model.Order;
import org.krmdemo.benchmarks.aurora.model.OrderStatus;
import org.krmdemo.benchmarks.aurora.model.OrderType;
import org.krmdemo.benchmarks.aurora.model.RuntimeInfo;
import org.krmdemo.benchmarks.aurora.model.ShippingInfo;
import org.testcontainers.DockerClientFactory;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Currency;
import java.util.Date;
import java.util.List;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * What can be checked of the Firestore target without Firestore: its way of working (the database
 * of the URL, no index created, {@code hello}, the plan of a load) against a
 * {@code mongod} in Docker (a replica set: its update is a transaction), the token, and that the
 * setup script creates the indexes of the code. Whether Firestore itself accepts all of it, only a
 * run against it can tell.
 */
class FirestoreModeTest {

    @Test
    void crudWithoutCreatingAnything() throws Exception {
        assumeTrue(DockerClientFactory.instance().isDockerAvailable(), "no Docker here");
        try (MongoReplicaSet server = new MongoReplicaSet();
             MongoTarget mongod = MongoTarget.remote("other", server.url("").getConnectionString())) {
            try (MongoTarget db = MongoTarget.firestore(server.url("aurora-benchmark"), null)) {
                assertEquals("firestore", db.name());
                assertEquals(BenchTarget.Kind.CLOUD, db.kind());
                db.ping();
                Order one = db.create(order("fs-u1"));
                Order two = db.create(order("fs-u1"));
                db.create(order("fs-u2"));
                assertEquals(1L, db.load(one.orderId()).orElseThrow().version());
                assertTrue(mongod.load(one.orderId()).isEmpty(), "it is in the database of the URL, not in the other one");

                assertEquals(2L, db.update(one.withStatus(OrderStatus.CANCELLED)).version());
                assertThrows(IllegalStateException.class, () -> db.update(one.withStatus(OrderStatus.PAUSED)));

                assertEquals(List.of(two.orderId(), one.orderId()),
                        db.byUser("fs-u1", null).stream().map(Order::orderId).toList());
                assertEquals(1, db.byUser("fs-u1", OrderStatus.ACTIVE).size());
                assertEquals(2, db.byAccount("ACC-fs-u1").size());
                assertEquals(two.orderId(), db.lookup("fs-u1", OrderType.EXPRESS).orElseThrow().orderId());
                assertEquals(2, db.latestOrderPerUser("fs-").orElseThrow());

                assertTrue(db.delete(two.orderId()));
                assertFalse(db.delete(two.orderId()));
                assertEquals(2, db.deleteByUserPrefix("fs-"));
                assertFalse(db.about().contains("112"), db.about());
            }
        }
    }

    @Test
    void theUrlNamesTheDatabase() {
        assertThrows(IllegalArgumentException.class,
                () -> MongoTarget.firestore(new ConnectionString("mongodb://localhost:27017"), null));
    }

    @Test
    void theTokenOfGoogleGoesToTheDriver() {
        Date inAnHour = Date.from(Instant.now().plus(1, ChronoUnit.HOURS));
        MongoCredential.OidcCallbackResult result = MongoTarget
                .tokenOf(GoogleCredentials.create(new AccessToken("a-token", inAnHour))).onRequest(null);
        assertEquals("a-token", result.getAccessToken());
    }

    /** Firestore gets its indexes from the script, MongoDB from the code: they must be the same. */
    @Test
    void theSetupScriptCreatesTheSameIndexes() throws Exception {
        String script = Files.readString(Path.of("infra", "google", "bootstrap.sh"));
        List<List<String>> there = Pattern.compile("^index (payload\\S*(?: payload\\S*)*)$", Pattern.MULTILINE)
                .matcher(script).results().map((MatchResult m) -> List.of(m.group(1).split(" "))).toList();
        assertEquals(MongoTarget.INDEXES, there);
        assertTrue(script.contains("COLLECTION=" + MongoTarget.COLLECTION + "\n"));
    }

    static Order order(String userId) {
        return new Order(null, OrderType.EXPRESS, OrderStatus.ACTIVE, userId,
                new AccountInfo("ACC-" + userId, "main"), new ShippingInfo("ADDR-" + userId, "US"),
                Currency.getInstance("USD"),
                new LimitsInfo(new BigDecimal("1"), new BigDecimal("10"), new BigDecimal("5.00"), new BigDecimal("100.00")),
                new AuditInfo("firestore-mode-test/1.0", Instant.now(), new RuntimeInfo("test", Instant.now(), "test")),
                null, null, null);
    }
}
