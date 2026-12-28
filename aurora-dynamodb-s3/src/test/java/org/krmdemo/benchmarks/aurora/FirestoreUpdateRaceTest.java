package org.krmdemo.benchmarks.aurora;

import com.mongodb.ConnectionString;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.Updates;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.junit.jupiter.api.Test;
import org.krmdemo.benchmarks.aurora.MongoTarget.VersionCheck;
import org.krmdemo.benchmarks.aurora.model.Order;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.GenericContainer;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Which kind of update refuses a stale one? On 2026-12-28 the race of the benchmark let nearly all of its 16
 * threads win on Firestore with {@code updateOne({_id, version}, …)}, where a {@code mongod} lets one win.
 *
 * <p>The race again, for each {@link VersionCheck}, but so that the stored document tells what happened. Every
 * racer writes its own mark, adds one to a counter and its mark to a list, and reads the document after it was told
 * that it had won:
 * <ul>
 *   <li>one winner, one write: the check works;</li>
 *   <li>several winners and as many writes: stale updates are applied one after another;</li>
 *   <li>several winners, one write, but the winners saw different marks: they overwrote each other, updates are lost;</li>
 *   <li>several winners, one write and one mark: only the answer is wrong.</li>
 * </ul>
 * In every build against a {@code mongod} in Docker (a replica set, for the transactions). Against Firestore
 * by hand: the workflow google-cloud, {@code firestore-updates}.
 */
class FirestoreUpdateRaceTest {

    private static final int ROUNDS = 20;
    private static final int RACERS = 16;
    private static final int ALONE = 40;
    private static final String USERS = "bench-firestore-updates-";
    private static final Path REPORT = Path.of("target", "benchmark", "firestore-updates.md");

    /** One round: how many were told that they had won, and what the document shows. */
    private record Round(int winners, int writes, int marks, int marksSeen, int version, boolean staleRefusedLater) {}

    @Test
    void onMongod() throws Exception {
        assumeTrue(DockerClientFactory.instance().isDockerAvailable(), "no Docker here");
        try (GenericContainer<?> mongod = new GenericContainer<>("mongo:8.0").withExposedPorts(27017)
                .withCommand("--replSet", "rs0")) {
            mongod.start();
            String server = "mongodb://" + mongod.getHost() + ":" + mongod.getMappedPort(27017);
            startReplicaSet(server + "/?directConnection=true");
            try (MongoTarget db = MongoTarget.firestore(
                    new ConnectionString(server + "/aurora-benchmark?directConnection=true"), null)) {
                Map<VersionCheck, List<Round>> races = compare(db);
                races.forEach((how, rounds) -> rounds.forEach(r ->
                        assertEquals(new Round(1, 1, 1, 1, 2, true), r, how.how)));
            }
        }
    }

    /** Reports, does not judge: what comes out decides which kind the benchmark uses. */
    @Test
    void onFirestore() throws Exception {
        String url = System.getenv("BENCH_FIRESTORE_URL");
        assumeTrue(Boolean.getBoolean("bench.firestore.updates") && url != null && !url.isBlank(), "not asked for");
        try (MongoTarget db = MongoTarget.firestore(url)) {
            compare(db);
        }
    }

    private static Map<VersionCheck, List<Round>> compare(MongoTarget db) throws Exception {
        db.deleteByUserPrefix(USERS);
        ExecutorService pool = Executors.newFixedThreadPool(RACERS);
        try {
            Map<VersionCheck, OpStats> alone = new EnumMap<>(VersionCheck.class);
            Map<VersionCheck, List<Round>> races = new EnumMap<>(VersionCheck.class);
            // in turns, so that all kinds see the same network; the first few are a warm-up
            for (int i = -5; i < ALONE; i++) {
                for (VersionCheck how : VersionCheck.values()) {
                    UUID id = db.create(FirestoreModeTest.order(USERS + "alone")).orderId();
                    long t0 = System.nanoTime();
                    boolean won = db.change(how, version(id, 1), change("alone"));
                    if (i >= 0) {
                        alone.computeIfAbsent(how, h -> new OpStats(h.how)).since(t0);
                    }
                    assertEquals(true, won, how.how + ", nobody else there");
                }
            }
            for (int i = 0; i < ROUNDS; i++) {
                for (VersionCheck how : VersionCheck.values()) {
                    races.computeIfAbsent(how, h -> new ArrayList<>()).add(round(db, pool, how));
                }
            }
            report(db, alone, races);
            return races;
        } finally {
            pool.shutdownNow();
            db.deleteByUserPrefix(USERS);
        }
    }

    private static Round round(MongoTarget db, ExecutorService pool, VersionCheck how) throws Exception {
        Order order = db.create(FirestoreModeTest.order(USERS + "race"));
        UUID id = order.orderId();
        Set<String> seen = ConcurrentHashMap.newKeySet();
        CountDownLatch go = new CountDownLatch(1);
        List<Future<Boolean>> attempts = new ArrayList<>();
        for (int k = 0; k < RACERS; k++) {
            String mark = "racer-" + k;
            attempts.add(pool.submit(() -> {
                go.await();
                boolean won = db.change(how, version(id, 1), change(mark));
                if (won) {
                    seen.add(stored(db, id).getString("mark"));
                }
                return won;
            }));
        }
        go.countDown();
        int winners = 0;
        for (Future<Boolean> attempt : attempts) {
            winners += attempt.get() ? 1 : 0;
        }
        Document after = stored(db, id);
        seen.add(after.getString("mark"));
        boolean refusedLater = !db.change(how, version(id, 1), change("too-late"));
        return new Round(winners, ((Number) after.get("writes")).intValue(), after.getList("marks", String.class).size(),
                seen.size(), after.getInteger("version"), refusedLater);
    }

    private static Bson version(UUID id, int expected) {
        return Filters.and(Filters.eq("_id", id), Filters.eq("version", expected));
    }

    private static Bson change(String mark) {
        return Updates.combine(Updates.set("version", 2), Updates.set("mark", mark), Updates.inc("writes", 1),
                Updates.push("marks", mark));
    }

    private static Document stored(MongoTarget db, UUID id) {
        return db.orders().find(Filters.eq("_id", id)).first();
    }

    private static void report(MongoTarget db, Map<VersionCheck, OpStats> alone, Map<VersionCheck, List<Round>> races)
            throws Exception {
        StringBuilder md = new StringBuilder("## Which update refuses a stale one?\n\n" + db.about() + "\n\n"
                + ROUNDS + " rounds of " + RACERS + " threads that change the same order from version 1; every list has a number for each round.\n\n"
                + "| kind | alone, p50 / p90, ms | rounds with one winner | told that they won | writes counted in the document"
                + " | marks in its list | different marks that the winners saw | a stale update after the race is refused |\n"
                + "|---|--:|--:|---|---|---|---|--:|\n");
        races.forEach((how, rounds) -> md.append(String.format(Locale.ROOT, "| %s | %.1f / %.1f | %d of %d | %s | %s | %s | %s | %d of %d |%n",
                how.how, alone.get(how).p(50), alone.get(how).p(90),
                rounds.stream().filter(r -> r.winners == 1).count(), rounds.size(),
                each(rounds.stream().mapToInt(Round::winners).toArray()), each(rounds.stream().mapToInt(Round::writes).toArray()),
                each(rounds.stream().mapToInt(Round::marks).toArray()), each(rounds.stream().mapToInt(Round::marksSeen).toArray()),
                rounds.stream().filter(Round::staleRefusedLater).count(), rounds.size())));
        Files.createDirectories(REPORT.getParent());
        Files.writeString(REPORT, md);
        System.out.println(md);
    }

    private static String each(int[] numbers) {
        return Arrays.toString(numbers).replaceAll("[\\[\\],]", "");
    }

    private static void startReplicaSet(String url) throws InterruptedException {
        try (MongoClient admin = MongoClients.create(url)) {
            admin.getDatabase("admin").runCommand(new Document("replSetInitiate", new Document("_id", "rs0")
                    .append("members", List.of(new Document("_id", 0).append("host", "localhost:27017")))));
            for (int i = 0; i < 100; i++) {
                if (Boolean.TRUE.equals(admin.getDatabase("admin").runCommand(new Document("hello", 1)).getBoolean("isWritablePrimary"))) {
                    return;
                }
                Thread.sleep(200);
            }
            throw new IllegalStateException("the replica set has no primary");
        }
    }
}
