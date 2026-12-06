package org.krmdemo.benchmarks.aurora;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.krmdemo.benchmarks.aurora.model.AuditInfo;
import org.krmdemo.benchmarks.aurora.model.DdaAccInfo;
import org.krmdemo.benchmarks.aurora.model.InvAccInfo;
import org.krmdemo.benchmarks.aurora.model.Order;
import org.krmdemo.benchmarks.aurora.model.OrderStatus;
import org.krmdemo.benchmarks.aurora.model.OrderType;
import org.krmdemo.benchmarks.aurora.model.RuntimeInfo;
import org.krmdemo.benchmarks.aurora.model.ThresholdsInfo;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Currency;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * The CRUD benchmark: the same scenario on every database that this run can reach, in three
 * phases on each of them.
 *
 * <ol>
 *   <li><b>One thread</b>, {@code bench.latency.orders} orders (500 by default): the latency of
 *       one request. Ping; create, load, update (with the version check); the searches per user
 *       (not on S3); the newest order of every user in one query (where there is one); delete.</li>
 *   <li><b>In parallel</b>, {@code bench.orders} orders (10 000 by default) on as many threads as
 *       suit the target (from 8 for H2 to 100 for DynamoDB and S3, at most
 *       {@code bench.threads.max}): the same steps, one after another, each step by all threads at
 *       once; every thread has its own users and its own connection. Operations per second.</li>
 *   <li><b>The race</b>: 20 rounds of 16 threads that update the same order from the same version
 *       at the same moment. Exactly one of them may win, the version grows by one. A check of the
 *       optimistic lock, not a measurement: the test fails when a target lets two of them win.</li>
 * </ol>
 *
 * The local targets (H2, the embedded Postgres, the embedded DynamoDB, the embedded MongoDB)
 * always take part, MySQL in Docker when Docker is there. Aurora PostgreSQL takes part when
 * {@code BENCH_PG_URL}, {@code BENCH_PG_USER} and {@code BENCH_PG_PASSWORD} are set, Aurora MySQL
 * when {@code BENCH_MYSQL_URL}, {@code BENCH_MYSQL_USER} and {@code BENCH_MYSQL_PASSWORD} are set,
 * DynamoDB when {@code BENCH_DDB_TABLE} is set, S3 when {@code BENCH_S3_BUCKET} is set, S3 Express
 * when {@code BENCH_S3X_BUCKET} is set (all with AWS credentials and region in the environment),
 * MongoDB Atlas when {@code BENCH_MONGO_URL} is set.
 *
 * <p>The test explains its own numbers: {@link BenchReport} writes
 * {@code target/benchmark/summary.md}; the workflow only shows that file on the summary page of the run.
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class CrudBenchmarkTest {

    static final int LATENCY_ORDERS = Integer.getInteger("bench.latency.orders", 500);
    static final int LOAD_ORDERS = Integer.getInteger("bench.orders", 10_000);
    static final int MAX_THREADS = Integer.getInteger("bench.threads.max", 100);
    static final int ORDERS_PER_USER = 10;
    static final int RACE_ROUNDS = 20;
    static final int RACE_THREADS = 16;

    private static final Path REPORTS = Path.of("target", "benchmark");
    private static final OrderType[] TYPES = OrderType.values();
    private static final OrderStatus[] UPDATED_STATUSES = {OrderStatus.PAUSED, OrderStatus.ACTIVE, OrderStatus.CANCELLED};
    private static final BenchReport REPORT = new BenchReport(LATENCY_ORDERS, LOAD_ORDERS, ORDERS_PER_USER);

    @AfterAll
    static void writeReport() throws IOException {
        REPORT.write(REPORTS);
        System.out.println(REPORT.markdown());
    }

    /** The threads of the parallel phase: what suits the target, at most {@code bench.threads.max}. */
    private static int threads(int suits) {
        return Math.max(1, Math.min(suits, MAX_THREADS));
    }

    /** Connections for a target: one per thread of the parallel phase or of the race. */
    private static int connections(int threads) {
        return Math.max(threads, RACE_THREADS);
    }

    // ---------------------------------------------------------------- local: on this machine
    // As many threads as the runner has use for: the database runs on the same 4 vCPUs.

    @Test
    @org.junit.jupiter.api.Order(1)
    void h2() throws Exception {
        int t = threads(8);
        try (H2Target h2 = new H2Target(connections(t))) {
            run(h2, h2.firstConnect, prefix -> 0, t);
        }
    }

    @Test
    @org.junit.jupiter.api.Order(2)
    void embeddedPostgres() throws Exception {
        int t = threads(16);
        try (PostgresTarget pg = PostgresTarget.embedded(connections(t))) {
            run(pg, pg.firstConnect, pg::deleteByUserPrefix, t);
        }
    }

    @Test
    @org.junit.jupiter.api.Order(3)
    void embeddedDynamoDb() throws Exception {
        try (DynamoDbTarget ddb = DynamoDbTarget.embedded()) {
            run(ddb, null, prefix -> 0, threads(8));
        }
    }

    @Test
    @org.junit.jupiter.api.Order(4)
    void embeddedMongo() throws Exception {
        try (MongoTarget mongo = MongoTarget.embedded()) {
            run(mongo, null, mongo::deleteByUserPrefix, threads(16));
        }
    }

    /** MySQL 8.0 in Docker: the local twin of Aurora MySQL; skipped where there is no Docker. */
    @Test
    @org.junit.jupiter.api.Order(5)
    void dockerMySql() throws Exception {
        assumeTrue(org.testcontainers.DockerClientFactory.instance().isDockerAvailable(), "no Docker here");
        int t = threads(16);
        try (MySqlTarget mysql = MySqlTarget.docker(connections(t))) {
            run(mysql, mysql.firstConnect, mysql::deleteByUserPrefix, t);
        }
    }

    // ---------------------------------------------------------------- cloud: AWS
    // The threads mostly wait for the network: many of them, as far as the database allows.

    /** Aurora PostgreSQL at 2 ACU at most allows a few hundred connections: 64 are far from it. */
    @Test
    @org.junit.jupiter.api.Order(6)
    void auroraPostgres() throws Exception {
        String url = System.getenv("BENCH_PG_URL");
        assumeTrue(url != null && !url.isBlank(), "BENCH_PG_URL is not set");
        int t = threads(64);
        try (PostgresTarget pg = PostgresTarget.remote("aurora-postgres", url,
                System.getenv("BENCH_PG_USER"), System.getenv("BENCH_PG_PASSWORD"), Duration.ofMinutes(3),
                connections(t))) {
            run(pg, pg.firstConnect, pg::deleteByUserPrefix, t);
        }
    }

    /** Aurora MySQL at 2 ACU at most allows about a hundred connections: 50. */
    @Test
    @org.junit.jupiter.api.Order(7)
    void auroraMySql() throws Exception {
        String url = System.getenv("BENCH_MYSQL_URL");
        assumeTrue(url != null && !url.isBlank(), "BENCH_MYSQL_URL is not set");
        int t = threads(50);
        try (MySqlTarget mysql = MySqlTarget.remote("aurora-mysql", url,
                System.getenv("BENCH_MYSQL_USER"), System.getenv("BENCH_MYSQL_PASSWORD"), Duration.ofMinutes(3),
                connections(t))) {
            run(mysql, mysql.firstConnect, mysql::deleteByUserPrefix, t);
        }
    }

    @Test
    @org.junit.jupiter.api.Order(8)
    void dynamoDb() throws Exception {
        String table = System.getenv("BENCH_DDB_TABLE");
        assumeTrue(table != null && !table.isBlank(), "BENCH_DDB_TABLE is not set");
        int t = threads(100);
        try (DynamoDbTarget ddb = DynamoDbTarget.aws(table, connections(t))) {
            run(ddb, null, prefix -> 0, t);
        }
    }

    @Test
    @org.junit.jupiter.api.Order(9)
    void s3() throws Exception {
        String bucket = System.getenv("BENCH_S3_BUCKET");
        assumeTrue(bucket != null && !bucket.isBlank(), "BENCH_S3_BUCKET is not set");
        int t = threads(100);
        try (S3Target s3 = S3Target.aws(bucket, connections(t))) {
            run(s3, null, prefix -> 0, t);
        }
    }

    @Test
    @org.junit.jupiter.api.Order(10)
    void s3Express() throws Exception {
        String bucket = System.getenv("BENCH_S3X_BUCKET");
        assumeTrue(bucket != null && !bucket.isBlank(), "BENCH_S3X_BUCKET is not set");
        int t = threads(100);
        try (S3Target s3 = S3Target.express(bucket, connections(t))) {
            run(s3, null, prefix -> 0, t);
        }
    }

    /** MongoDB Atlas (an M10 in AWS); the driver keeps a pool of up to 100 connections. */
    @Test
    @org.junit.jupiter.api.Order(11)
    void mongoAtlas() throws Exception {
        String url = System.getenv("BENCH_MONGO_URL");
        assumeTrue(url != null && !url.isBlank(), "BENCH_MONGO_URL is not set");
        try (MongoTarget mongo = MongoTarget.remote("mongodb-atlas", url)) {
            run(mongo, null, mongo::deleteByUserPrefix, threads(64));
        }
    }

    // ---------------------------------------------------------------- the three phases

    private interface Cleaner {
        int deleteByUserPrefix(String prefix);
    }

    private void run(BenchTarget db, Duration firstConnect, Cleaner leftovers, int threads) throws Exception {
        String prefix = "bench-" + db.name() + "-";
        int removed = leftovers.deleteByUserPrefix(prefix);
        String runPrefix = prefix + Long.toString(System.currentTimeMillis(), 36) + "-";
        Set<UUID> alive = ConcurrentHashMap.newKeySet();
        List<OpStats> sequential = new ArrayList<>();
        List<OpStats> parallel = new ArrayList<>();
        BenchReport.Race race = null;
        try {
            sequential(db, runPrefix + "s", alive, sequential);
            parallel(db, runPrefix + "p", threads, alive, parallel);
            race = race(db, runPrefix + "r", alive);
        } finally {
            for (UUID id : alive) {
                db.delete(id);
            }
            REPORT.add(new BenchReport.Result(db.kind(), db.name(), db.about(), firstConnect, removed,
                    threads, List.copyOf(sequential), List.copyOf(parallel), race));
            // after every target, not only at the end: a run that hits the job timeout still shows what it measured
            REPORT.write(REPORTS);
        }
        assertTrue(race.ok(), db.name() + ": the optimistic lock let more or fewer than one update win: " + race);
    }

    // ---------------------------------------------------------------- 1. one thread

    private void sequential(BenchTarget db, String userPrefix, Set<UUID> alive, List<OpStats> stats) {
        int n = LATENCY_ORDERS;
        int users = Math.max(1, n / ORDERS_PER_USER);
        Random random = new Random(42);

        OpStats ping = add(stats, "ping (round trip, no data)");
        for (int i = 0; i < n; i++) {
            long t0 = System.nanoTime();
            db.ping();
            ping.since(t0);
        }

        OpStats create = add(stats, "create");
        List<Order> orders = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            Order draft = newOrder(userPrefix + (i % users), TYPES[random.nextInt(TYPES.length)]);
            long t0 = System.nanoTime();
            Order saved = db.create(draft);
            create.since(t0);
            alive.add(saved.orderId());
            orders.add(saved);
        }

        OpStats load = add(stats, "load by id");
        for (Order o : orders) {
            long t0 = System.nanoTime();
            Order loaded = db.load(o.orderId()).orElseThrow();
            load.since(t0);
            assertEquals(1L, loaded.version());
        }

        OpStats update = add(stats, "update (version check)");
        for (int i = 0; i < orders.size(); i++) {
            Order changed = orders.get(i).withStatus(UPDATED_STATUSES[i % 3]);
            long t0 = System.nanoTime();
            Order saved = db.update(changed);
            update.since(t0);
            assertEquals(2L, saved.version());
        }

        if (db.searches()) {
            OpStats[] s = {add(stats, SEARCHES[0]), add(stats, SEARCHES[1]), add(stats, SEARCHES[2]), add(stats, SEARCHES[3])};
            int found = 0;
            for (int u = 0; u < users; u++) {
                found += searchUser(db, userPrefix + u, Math.min(ORDERS_PER_USER, n), s);
            }
            assertTrue(found > 0, "lookup found nothing");
        }

        if (db.searches() && db.latestOrderPerUser(userPrefix).isPresent()) {
            OpStats newest = add(stats, "search: newest order per user");
            for (int i = 0; i < 10; i++) {
                long t0 = System.nanoTime();
                OptionalInt count = db.latestOrderPerUser(userPrefix);
                newest.since(t0);
                assertEquals(users, count.orElseThrow());
            }
        }

        OpStats delete = add(stats, "delete");
        for (Order o : orders) {
            long t0 = System.nanoTime();
            boolean deleted = db.delete(o.orderId());
            delete.since(t0);
            assertTrue(deleted);
            alive.remove(o.orderId());
        }
    }

    private static final String[] SEARCHES = {
            "search: lookup(user, type)", "search: orders of a user",
            "search: active orders of a user", "search: orders of a DDA account"};

    /** The four searches of one user, timed into {@code s[0..3]}; 1 when lookup found an order. */
    private static int searchUser(BenchTarget db, String userId, int expected, OpStats[] s) {
        long t0 = System.nanoTime();
        int found = db.lookup(userId, OrderType.LIMIT).isPresent() ? 1 : 0;
        s[0].since(t0);

        t0 = System.nanoTime();
        int all = db.byUser(userId, null).size();
        s[1].since(t0);
        assertEquals(expected, all, "orders of " + userId);

        t0 = System.nanoTime();
        db.byUser(userId, OrderStatus.ACTIVE).forEach(o -> assertEquals(OrderStatus.ACTIVE, o.orderStatus()));
        s[2].since(t0);

        t0 = System.nanoTime();
        int dda = db.byDdaAccount("DDA-" + userId).size();
        s[3].since(t0);
        assertEquals(all, dda, "orders of DDA-" + userId);
        return found;
    }

    // ---------------------------------------------------------------- 2. in parallel

    /** What one thread does in one step: its share, timed into its own stats. */
    private interface Share {
        void run(int thread, OpStats mine) throws Exception;
    }

    private void parallel(BenchTarget db, String userPrefix, int threads, Set<UUID> alive, List<OpStats> stats)
            throws Exception {
        int users = Math.max(1, LOAD_ORDERS / ORDERS_PER_USER);
        // thread k owns the users k, k + threads, k + 2 × threads, …: no two threads touch the same order
        List<List<Order>> owned = new ArrayList<>();
        for (int k = 0; k < threads; k++) {
            owned.add(new ArrayList<>());
        }
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            stats.add(step(pool, threads, "create", (k, mine) -> {
                Random random = new Random(k);
                for (int u = k; u < users; u += threads) {
                    for (int j = 0; j < ORDERS_PER_USER; j++) {
                        Order draft = newOrder(userPrefix + u, TYPES[random.nextInt(TYPES.length)]);
                        long t0 = System.nanoTime();
                        Order saved = db.create(draft);
                        mine.since(t0);
                        alive.add(saved.orderId());
                        owned.get(k).add(saved);
                    }
                }
            }));
            stats.add(step(pool, threads, "load by id", (k, mine) -> {
                for (Order o : owned.get(k)) {
                    long t0 = System.nanoTime();
                    Order loaded = db.load(o.orderId()).orElseThrow();
                    mine.since(t0);
                    assertEquals(1L, loaded.version());
                }
            }));
            stats.add(step(pool, threads, "update (version check)", (k, mine) -> {
                List<Order> mineOrders = owned.get(k);
                for (int i = 0; i < mineOrders.size(); i++) {
                    Order changed = mineOrders.get(i).withStatus(UPDATED_STATUSES[i % 3]);
                    long t0 = System.nanoTime();
                    Order saved = db.update(changed);
                    mine.since(t0);
                    assertEquals(2L, saved.version());
                }
            }));
            if (db.searches()) {
                for (int q = 0; q < SEARCHES.length; q++) {
                    int query = q;
                    stats.add(step(pool, threads, SEARCHES[q], (k, mine) -> {
                        OpStats ignored = new OpStats("");
                        for (int u = k; u < users; u += threads) {
                            OpStats[] s = {ignored, ignored, ignored, ignored};
                            s[query] = mine;
                            searchOne(db, userPrefix + u, query, s);
                        }
                    }));
                }
            }
            stats.add(step(pool, threads, "delete", (k, mine) -> {
                for (Order o : owned.get(k)) {
                    long t0 = System.nanoTime();
                    boolean deleted = db.delete(o.orderId());
                    mine.since(t0);
                    assertTrue(deleted);
                    alive.remove(o.orderId());
                }
            }));
        } finally {
            pool.shutdownNow();
        }
    }

    /** One of the four searches of a user (the parallel phase times each kind as its own step). */
    private static void searchOne(BenchTarget db, String userId, int query, OpStats[] s) {
        long t0 = System.nanoTime();
        switch (query) {
            case 0 -> db.lookup(userId, OrderType.LIMIT);
            case 1 -> assertEquals(ORDERS_PER_USER, db.byUser(userId, null).size(), "orders of " + userId);
            case 2 -> db.byUser(userId, OrderStatus.ACTIVE).forEach(o -> assertEquals(OrderStatus.ACTIVE, o.orderStatus()));
            default -> assertEquals(ORDERS_PER_USER, db.byDdaAccount("DDA-" + userId).size(), "orders of DDA-" + userId);
        }
        s[query].since(t0);
    }

    /** All threads start the step together; the step ends when the last one is done. */
    private static OpStats step(ExecutorService pool, int threads, String op, Share share) throws Exception {
        List<OpStats> parts = new ArrayList<>();
        List<Callable<Void>> tasks = new ArrayList<>();
        CountDownLatch go = new CountDownLatch(1);
        for (int k = 0; k < threads; k++) {
            int thread = k;
            OpStats mine = new OpStats(op);
            parts.add(mine);
            tasks.add(() -> {
                go.await();
                share.run(thread, mine);
                return null;
            });
        }
        List<Future<Void>> running = tasks.stream().map(pool::submit).toList();
        long t0 = System.nanoTime();
        go.countDown();
        for (Future<Void> f : running) {
            try {
                f.get();
            } catch (ExecutionException e) {
                running.forEach(r -> r.cancel(true));
                throw e.getCause() instanceof Exception ex ? ex : e;
            }
        }
        return OpStats.merge(op, parts, System.nanoTime() - t0);
    }

    // ---------------------------------------------------------------- 3. the race

    private BenchReport.Race race(BenchTarget db, String userPrefix, Set<UUID> alive) throws Exception {
        List<Integer> winners = new ArrayList<>();
        Map<String, Integer> refusals = new TreeMap<>();
        boolean versionsOk = true;
        ExecutorService pool = Executors.newFixedThreadPool(RACE_THREADS);
        try {
            for (int round = 0; round < RACE_ROUNDS; round++) {
                Order order = db.create(newOrder(userPrefix + round, OrderType.LIMIT));
                alive.add(order.orderId());
                CountDownLatch go = new CountDownLatch(1);
                List<Future<RuntimeException>> attempts = new ArrayList<>();
                for (int t = 0; t < RACE_THREADS; t++) {
                    Order changed = order.withStatus(UPDATED_STATUSES[t % 3]);
                    attempts.add(pool.submit(() -> {
                        go.await();
                        try {
                            db.update(changed);
                            return null;
                        } catch (RuntimeException refused) {
                            return refused;
                        }
                    }));
                }
                go.countDown();
                int won = 0;
                for (Future<RuntimeException> a : attempts) {
                    RuntimeException refused = a.get();
                    if (refused == null) {
                        won++;
                    } else {
                        refusals.merge(refused.getClass().getSimpleName(), 1, Integer::sum);
                    }
                }
                winners.add(won);
                versionsOk &= db.load(order.orderId()).orElseThrow().version() == 2L;
                db.delete(order.orderId());
                alive.remove(order.orderId());
            }
        } finally {
            pool.shutdownNow();
        }
        return new BenchReport.Race(RACE_ROUNDS, RACE_THREADS, Collections.unmodifiableList(winners),
                Collections.unmodifiableMap(refusals), versionsOk);
    }

    // ---------------------------------------------------------------- helpers

    private static OpStats add(List<OpStats> stats, String op) {
        OpStats s = new OpStats(op);
        stats.add(s);
        return s;
    }

    private static Order newOrder(String userId, OrderType type) {
        return new Order(null, type, OrderStatus.ACTIVE, userId,
                new DdaAccInfo("DDA-" + userId, "BANK-1"),
                new InvAccInfo("INV-" + userId, "OCCD-1"),
                Currency.getInstance("USD"),
                new ThresholdsInfo(new BigDecimal("10.50"), new BigDecimal("500"), new BigDecimal("5"),
                        new BigDecimal("100")),
                new AuditInfo("crud-benchmark/1.0", Instant.now(),
                        new RuntimeInfo("runner", Instant.now(), "benchmark")),
                null, null, null);
    }
}
