package org.krmdemo.benchmarks.aurora;

import com.google.cloud.spanner.DatabaseId;
import com.google.cloud.spanner.InstanceConfigId;
import com.google.cloud.spanner.InstanceId;
import com.google.cloud.spanner.InstanceInfo;
import com.google.cloud.spanner.Spanner;
import com.google.cloud.spanner.SpannerOptions;
import org.junit.jupiter.api.Test;
import org.krmdemo.benchmarks.aurora.model.Order;
import org.krmdemo.benchmarks.aurora.model.OrderStatus;
import org.krmdemo.benchmarks.aurora.model.OrderType;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * The Spanner target against Google's emulator in Docker: the schema of {@code spanner.ddl}, every
 * query, the optimistic lock and the pollers. Not a target of the benchmark: the emulator keeps everything in
 * memory and allows one read-write transaction at a time, its speed says nothing about Spanner.
 */
class SpannerEmulatorTest {

    private static final String IMAGE = "gcr.io/cloud-spanner-emulator/emulator:1.5.63";
    private static final int GRPC = 9010;
    private static final int RACERS = 8;

    @Test
    void crudAndTheRace() throws Exception {
        assumeTrue(DockerClientFactory.instance().isDockerAvailable(), "no Docker here");
        try (GenericContainer<?> emulator = new GenericContainer<>(IMAGE).withExposedPorts(GRPC)
                .waitingFor(Wait.forLogMessage(".*Cloud Spanner emulator running.*\\n", 1))) {
            emulator.start();
            Spanner spanner = SpannerOptions.newBuilder().setProjectId("test")
                    .setEmulatorHost(emulator.getHost() + ":" + emulator.getMappedPort(GRPC))
                    .setBuiltInMetricsEnabled(false).build().getService();
            DatabaseId id = DatabaseId.of("test", "bench", "aurora-benchmark");
            spanner.getInstanceAdminClient().createInstance(InstanceInfo.newBuilder(InstanceId.of("test", "bench"))
                    .setInstanceConfigId(InstanceConfigId.of("test", "emulator-config"))
                    .setDisplayName("bench").setNodeCount(1).build()).get();
            spanner.getDatabaseAdminClient().createDatabase("bench", id.getDatabase(), ddl()).get();
            try (SpannerTarget db = new SpannerTarget(spanner, id, "the emulator")) {
                crud(db);
                race(db);
                db.byUser("sp-u1", null).forEach(left -> db.delete(left.orderId()));
                db.byUser("sp-race", null).forEach(left -> db.delete(left.orderId()));
                PollerRaceTest.race(db, 200, RACERS);
            }
        }
    }

    private static void crud(BenchTarget db) {
        db.ping();
        Order one = db.create(FirestoreModeTest.order("sp-u1"));
        Order two = db.create(FirestoreModeTest.order("sp-u1"));
        Order other = db.create(FirestoreModeTest.order("sp-u2"));
        Order loaded = db.load(one.orderId()).orElseThrow();
        assertEquals(1L, loaded.version());
        assertEquals(one.createdAt(), loaded.createdAt());
        assertEquals("sp-u1", loaded.userId());

        assertEquals(2L, db.update(one.withStatus(OrderStatus.CANCELLED)).version());
        assertThrows(IllegalStateException.class, () -> db.update(one.withStatus(OrderStatus.PAUSED)));
        assertEquals(OrderStatus.CANCELLED, db.load(one.orderId()).orElseThrow().orderStatus());

        assertEquals(List.of(two.orderId(), one.orderId()), db.byUser("sp-u1", null).stream().map(Order::orderId).toList());
        assertEquals(1, db.byUser("sp-u1", OrderStatus.ACTIVE).size());
        assertEquals(2, db.byAccount("ACC-sp-u1").size());
        assertEquals(two.orderId(), db.lookup("sp-u1", OrderType.EXPRESS).orElseThrow().orderId());
        assertEquals(2, db.latestOrderPerUser("sp-").orElseThrow());

        assertTrue(db.delete(two.orderId()));
        assertFalse(db.delete(two.orderId()));
        assertTrue(db.load(two.orderId()).isEmpty());
        assertTrue(db.delete(other.orderId()));
    }

    /** As in the benchmark, smaller: threads update the same order from the same version, one may win. */
    private static void race(BenchTarget db) throws Exception {
        Order order = db.create(FirestoreModeTest.order("sp-race"));
        ExecutorService pool = Executors.newFixedThreadPool(RACERS);
        try {
            List<Future<Order>> attempts = new ArrayList<>();
            for (int i = 0; i < RACERS; i++) {
                attempts.add(pool.submit(() -> db.update(order.withStatus(OrderStatus.PAUSED))));
            }
            int won = 0;
            for (Future<Order> attempt : attempts) {
                try {
                    attempt.get();
                    won++;
                } catch (ExecutionException refused) {
                    assertEquals(IllegalStateException.class, refused.getCause().getClass(), refused.toString());
                }
            }
            assertEquals(1, won);
            assertEquals(2L, db.load(order.orderId()).orElseThrow().version());
        } finally {
            pool.shutdownNow();
        }
    }

    /** The statements of the file that the workflow gives to gcloud. */
    private static List<String> ddl() throws Exception {
        String file = Files.readString(Path.of("infra", "google", "spanner.ddl")).replaceAll("(?m)--.*$", "");
        return Arrays.stream(file.split(";")).map(String::strip).filter(s -> !s.isEmpty()).toList();
    }
}
