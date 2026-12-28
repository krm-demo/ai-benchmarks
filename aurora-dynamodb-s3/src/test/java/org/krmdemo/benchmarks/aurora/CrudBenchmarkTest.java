package org.krmdemo.benchmarks.aurora;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.krmdemo.benchmarks.aurora.model.AuditInfo;
import org.krmdemo.benchmarks.aurora.model.AccountInfo;
import org.krmdemo.benchmarks.aurora.model.ShippingInfo;
import org.krmdemo.benchmarks.aurora.model.Order;
import org.krmdemo.benchmarks.aurora.model.OrderStatus;
import org.krmdemo.benchmarks.aurora.model.OrderType;
import org.krmdemo.benchmarks.aurora.model.RuntimeInfo;
import org.krmdemo.benchmarks.aurora.model.LimitsInfo;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Currency;
import java.util.EnumMap;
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
 * The CRUD benchmark: the same scenario on every database that this run can reach, as a matrix
 * of <b>table size × threads</b> on each of them, then the race of the optimistic lock and the race of
 * the pollers.
 *
 * <ol>
 *   <li><b>The table</b> is filled to each size of {@code bench.sizes} in turn (1 000 and
 *       {@code bench.orders}, 10 000 by default; ten orders per user), then {@code analyze()}
 *       brings the statistics of the query planner up to date (SQL targets).</li>
 *   <li><b>A cell</b> for every number of threads K of {@code bench.threads} (1, 2, 4 … 256) that
 *       suits the target: ping, create, load by id, update (with the version check), the four
 *       searches of a user (not on S3), the newest order of every user (where there is one query
 *       for it), delete. Each operation as one step: all K threads start together, each does
 *       {@code ops(K) / K} of them; the cell keeps the latencies (p50, p99) and the operations per
 *       second on the clock. K = 1 is the latency of one request; ops/s(K) ÷ ops/s(1) is the
 *       <i>speedup</i>, speedup ÷ K the <i>parallel efficiency</i>. A cell creates its own orders
 *       and deletes them at its end, so the table keeps its size; loads and searches go to random
 *       orders and users of the table.</li>
 *   <li><b>The race</b>: 20 rounds of 16 threads that update the same order from the same version
 *       at the same moment. Exactly one of them may win, the version grows by one. A check of the
 *       optimistic lock, not a measurement: the test fails when a target lets two of them win.</li>
 *   <li><b>The pollers</b> ({@link PollerRace}): as many as the target has threads empty the full table at
 *       once, each order taken exactly once, or the test fails.</li>
 * </ol>
 *
 * The local targets (H2, the embedded Postgres, the embedded DynamoDB, the embedded MongoDB)
 * always take part, MySQL in Docker when Docker is there. Aurora PostgreSQL takes part when
 * {@code BENCH_PG_URL}, {@code BENCH_PG_USER} and {@code BENCH_PG_PASSWORD} are set, Aurora MySQL
 * when {@code BENCH_MYSQL_URL}, {@code BENCH_MYSQL_USER} and {@code BENCH_MYSQL_PASSWORD} are set,
 * DynamoDB when {@code BENCH_DDB_TABLE} is set, S3 when {@code BENCH_S3_BUCKET} is set, S3 Express
 * when {@code BENCH_S3X_BUCKET} is set (all with AWS credentials and region in the environment),
 * MongoDB Atlas when {@code BENCH_MONGO_URL} is set, Firestore when {@code BENCH_FIRESTORE_URL} is
 * set and Spanner when {@code BENCH_SPANNER_DATABASE} is set (both with Google's Application Default
 * Credentials).
 *
 * <p>The test explains its own numbers: {@link BenchReport} writes
 * {@code target/benchmark/summary.md} and {@code results.json}.
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class CrudBenchmarkTest {

    /** The largest table; the sizes of {@code bench.sizes} above it are left out. */
    static final int MAX_TABLE = Integer.getInteger("bench.orders", 10_000);
    /**
     * The table sizes. One by default: the first full matrix (2026-12-07) gave the same numbers on
     * 1 000 and 10 000 orders for everything but the query over the whole table.
     */
    static final List<Integer> SIZES = sizes(System.getProperty("bench.sizes", String.valueOf(MAX_TABLE)));
    /**
     * The ladder of threads; each target adds its own most (32 locally, 64 for Aurora MySQL, 100
     * for Atlas, Firestore and Spanner, 128 for Aurora PostgreSQL). The full ladder 1, 2, 4 … 256 of the first matrix
     * showed the cloud targets in proportion all the way (ops/s ≈ K ÷ ping): every fourth step
     * says the same.
     */
    static final List<Integer> LADDER = ints(System.getProperty("bench.threads", "1,4,16,64,256"));
    static final int MAX_THREADS = Integer.getInteger("bench.threads.max", 256);
    /** Operations of one kind in one cell: at least this many … */
    static final int MIN_OPS = Integer.getInteger("bench.ops.min", 100);
    /** … and at least this many for every thread. */
    static final int OPS_PER_THREAD = Integer.getInteger("bench.ops.perThread", 20);
    static final int ORDERS_PER_USER = 10;
    static final int RACE_ROUNDS = 20;
    static final int RACE_THREADS = 16;

    private static final Path REPORTS = Path.of("target", "benchmark");
    private static final OrderType[] TYPES = OrderType.values();
    private static final OrderStatus[] UPDATED_STATUSES = {OrderStatus.PAUSED, OrderStatus.ACTIVE, OrderStatus.CANCELLED};
    private static final BenchReport REPORT = new BenchReport();

    @AfterAll
    static void writeReport() throws IOException {
        REPORT.write(REPORTS);
        System.out.println(REPORT.markdown());
    }

    /** The operations of one kind in a cell of K threads: a multiple of K, every thread the same share. */
    static int ops(int threads) {
        int m = Math.max(MIN_OPS, OPS_PER_THREAD * threads);
        return (m + threads - 1) / threads * threads;
    }

    /** The numbers of threads that suit a target: the ladder up to {@code suits} and {@code bench.threads.max}, and that most. */
    private static List<Integer> ladder(int suits) {
        int cap = Math.min(suits, MAX_THREADS);
        return java.util.stream.Stream.concat(LADDER.stream().filter(k -> k >= 1 && k <= cap), java.util.stream.Stream.of(cap))
                .distinct().sorted().toList();
    }

    /** Connections for a target: one per thread of its biggest cell or of the race. */
    private static int connections(int suits) {
        List<Integer> l = ladder(suits);
        return Math.max(l.get(l.size() - 1), RACE_THREADS);
    }

    private static List<Integer> ints(String csv) {
        return Arrays.stream(csv.split(",")).map(String::trim).filter(x -> !x.isEmpty())
                .map(Integer::parseInt).distinct().sorted().toList();
    }

    private static List<Integer> sizes(String csv) {
        List<Integer> l = ints(csv).stream().filter(n -> n >= ORDERS_PER_USER && n <= MAX_TABLE).toList();
        return l.isEmpty() ? List.of(MAX_TABLE) : l;
    }

    // ---------------------------------------------------------------- local: on this machine
    // Up to 32 threads: the database runs on the runner's 4 vCPUs too, the matrix shows where it stops.

    @Test
    @org.junit.jupiter.api.Order(1)
    void h2() throws Exception {
        int t = 32;
        try (H2Target h2 = new H2Target(connections(t))) {
            run(h2, h2.firstConnect, prefix -> 0, t);
        }
    }

    @Test
    @org.junit.jupiter.api.Order(2)
    void embeddedPostgres() throws Exception {
        int t = 32;
        try (PostgresTarget pg = PostgresTarget.embedded(connections(t))) {
            run(pg, pg.firstConnect, pg::deleteByUserPrefix, t);
        }
    }

    @Test
    @org.junit.jupiter.api.Order(3)
    void embeddedDynamoDb() throws Exception {
        try (DynamoDbTarget ddb = DynamoDbTarget.embedded()) {
            run(ddb, null, prefix -> 0, 32);
        }
    }

    @Test
    @org.junit.jupiter.api.Order(4)
    void embeddedMongo() throws Exception {
        try (MongoTarget mongo = MongoTarget.embedded()) {
            run(mongo, null, mongo::deleteByUserPrefix, 32);
        }
    }

    /** MySQL 8.0 in Docker: the local twin of Aurora MySQL; skipped where there is no Docker. */
    @Test
    @org.junit.jupiter.api.Order(5)
    void dockerMySql() throws Exception {
        assumeTrue(org.testcontainers.DockerClientFactory.instance().isDockerAvailable(), "no Docker here");
        int t = 32;
        try (MySqlTarget mysql = MySqlTarget.docker(connections(t))) {
            run(mysql, mysql.firstConnect, mysql::deleteByUserPrefix, t);
        }
    }

    // ---------------------------------------------------------------- cloud: AWS, Atlas, Google
    // The threads mostly wait for the network: as many as the database allows connections.

    /** Aurora PostgreSQL at 2 ACU at most allows a few hundred connections: up to 128 threads. */
    @Test
    @org.junit.jupiter.api.Order(6)
    void auroraPostgres() throws Exception {
        String url = System.getenv("BENCH_PG_URL");
        assumeTrue(url != null && !url.isBlank(), "BENCH_PG_URL is not set");
        int t = 128;
        try (PostgresTarget pg = PostgresTarget.remote("aurora-postgres", url,
                System.getenv("BENCH_PG_USER"), System.getenv("BENCH_PG_PASSWORD"), Duration.ofMinutes(3),
                connections(t))) {
            run(pg, pg.firstConnect, pg::deleteByUserPrefix, t);
        }
    }

    /** Aurora MySQL at 2 ACU at most allows about a hundred connections: up to 64 threads. */
    @Test
    @org.junit.jupiter.api.Order(7)
    void auroraMySql() throws Exception {
        String url = System.getenv("BENCH_MYSQL_URL");
        assumeTrue(url != null && !url.isBlank(), "BENCH_MYSQL_URL is not set");
        int t = 64;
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
        int t = 256;
        try (DynamoDbTarget ddb = DynamoDbTarget.aws(table, connections(t))) {
            run(ddb, null, prefix -> 0, t);
        }
    }

    @Test
    @org.junit.jupiter.api.Order(9)
    void s3() throws Exception {
        String bucket = System.getenv("BENCH_S3_BUCKET");
        assumeTrue(bucket != null && !bucket.isBlank(), "BENCH_S3_BUCKET is not set");
        int t = 256;
        try (S3Target s3 = S3Target.aws(bucket, connections(t))) {
            run(s3, null, prefix -> 0, t);
        }
    }

    @Test
    @org.junit.jupiter.api.Order(10)
    void s3Express() throws Exception {
        String bucket = System.getenv("BENCH_S3X_BUCKET");
        assumeTrue(bucket != null && !bucket.isBlank(), "BENCH_S3X_BUCKET is not set");
        int t = 256;
        try (S3Target s3 = S3Target.express(bucket, connections(t))) {
            run(s3, null, prefix -> 0, t);
        }
    }

    /** MongoDB Atlas (an M10 in AWS); the driver keeps a pool of up to 100 connections, enough with waiting. */
    @Test
    @org.junit.jupiter.api.Order(11)
    void mongoAtlas() throws Exception {
        String url = System.getenv("BENCH_MONGO_URL");
        assumeTrue(url != null && !url.isBlank(), "BENCH_MONGO_URL is not set");
        try (MongoTarget mongo = MongoTarget.remote("mongodb-atlas", url)) {
            run(mongo, null, mongo::deleteByUserPrefix, 100);
        }
    }

    /** Firestore (Enterprise edition) through its MongoDB API: the code, the driver's pool and the threads of Atlas. */
    @Test
    @org.junit.jupiter.api.Order(12)
    void firestore() throws Exception {
        String url = System.getenv("BENCH_FIRESTORE_URL");
        assumeTrue(url != null && !url.isBlank(), "BENCH_FIRESTORE_URL is not set");
        try (MongoTarget firestore = MongoTarget.firestore(url)) {
            run(firestore, null, firestore::deleteByUserPrefix, 100);
        }
    }

    /**
     * Spanner with 100 processing units, the least there is: up to 100 threads. A tenth of a node has a
     * tenth of its processor, so the limit in the report is that of this size, not of Spanner.
     */
    @Test
    @org.junit.jupiter.api.Order(13)
    void spanner() throws Exception {
        String database = System.getenv("BENCH_SPANNER_DATABASE");
        assumeTrue(database != null && !database.isBlank(), "BENCH_SPANNER_DATABASE is not set");
        try (SpannerTarget spanner = SpannerTarget.remote(database)) {
            run(spanner, null, prefix -> 0, 100);
        }
    }

    // ---------------------------------------------------------------- the matrix

    private interface Cleaner {
        int deleteByUserPrefix(String prefix);
    }

    private void run(BenchTarget db, Duration firstConnect, Cleaner leftovers, int suits) throws Exception {
        List<Integer> ladder = ladder(suits);
        int most = ladder.get(ladder.size() - 1);
        String prefix = "bench-" + db.name() + "-";
        int removed = leftovers.deleteByUserPrefix(prefix);
        String runPrefix = prefix + Long.toString(System.currentTimeMillis(), 36) + "-";
        String base = runPrefix + "b";
        Set<UUID> alive = ConcurrentHashMap.newKeySet();
        List<UUID> table = Collections.synchronizedList(new ArrayList<>());
        List<OpStats> fills = new ArrayList<>();
        List<BenchReport.Cell> cells = new ArrayList<>();
        BenchReport.Race race = null;
        List<PollerRace.Result> polls = new ArrayList<>();
        BenchReport.Cell warmUp = null;
        Map<BenchCost.Part, Double> seconds = new EnumMap<>(BenchCost.Part.class);
        long since = System.nanoTime();
        ExecutorService pool = Executors.newFixedThreadPool(Math.max(most, RACE_THREADS));
        try {
            boolean newest = false;
            for (int size : SIZES) {
                fills.add(fill(db, pool, most, base, table.size() / ORDERS_PER_USER, size / ORDERS_PER_USER, table, alive));
                db.analyze();
                since = took(seconds, BenchCost.Part.FILL, since);
                if (cells.isEmpty()) {
                    newest = db.searches() && db.latestOrderPerUser(base).isPresent();
                    // warm-up, not counted: JIT, connection pools, caches, a database just woken up;
                    // otherwise the first cell (K = 1) is slower than it is, and every speedup too big
                    warmUp = cell(db, pool, Math.min(WARM_UP_THREADS, most), size, base, newest, List.copyOf(table),
                            runPrefix + "w-", alive);
                }
                for (int k : ladder) {
                    cells.add(cell(db, pool, k, size, base, newest, List.copyOf(table),
                            runPrefix + "c" + size + "-" + k + "-", alive));
                    since = took(seconds, BenchCost.Part.MATRIX, since);
                    // after every cell: a run that hits the job timeout still shows what it measured
                    REPORT.put(result(db, firstConnect, removed, ladder, fills, cells, null, polls, warmUp, seconds));
                    REPORT.write(REPORTS);
                }
            }
            race = race(db, runPrefix + "r", alive);
            since = took(seconds, BenchCost.Part.UPDATE_RACE, since);
            REPORT.put(result(db, firstConnect, removed, ladder, fills, cells, race, polls, warmUp, seconds));
            REPORT.write(REPORTS);
            // last, because it empties the table; what it takes, nobody has to delete any more
            for (OrderPoller poller : db.pollers()) {
                if (!polls.isEmpty()) {
                    table.clear();
                    fill(db, pool, most, runPrefix + "p" + polls.size() + "-", 0, MAX_TABLE / ORDERS_PER_USER, table, alive);
                    db.analyze();
                }
                polls.add(PollerRace.run(poller, most, Set.copyOf(table), alive));
                since = took(seconds, BenchCost.Part.POLLER_RACE, since);
            }
        } finally {
            pool.shutdownNow();
            deleteAll(db, Math.min(most, RACE_THREADS), alive);
            took(seconds, BenchCost.Part.CLEANUP, since);
            REPORT.put(result(db, firstConnect, removed, ladder, fills, cells, race, polls, warmUp, seconds));
            REPORT.write(REPORTS);
        }
        assertTrue(race.ok(), db.name() + ": the optimistic lock let more or fewer than one update win: " + race);
        for (PollerRace.Result p : polls) {
            assertTrue(p.ok(), db.name() + ": the pollers did not take every order exactly once: " + p);
        }
    }

    /** Adds the time since {@code since} to a part of the run; returns now. */
    private static long took(Map<BenchCost.Part, Double> seconds, BenchCost.Part part, long since) {
        long now = System.nanoTime();
        seconds.merge(part, (now - since) / 1e9, Double::sum);
        return now;
    }

    /** What the run left in the table, by a few threads at once: one after the other takes minutes over the network. */
    private static void deleteAll(BenchTarget db, int threads, Set<UUID> alive) throws Exception {
        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            List<Future<Boolean>> deletes = alive.stream().map(id -> pool.submit(() -> db.delete(id))).toList();
            for (Future<Boolean> d : deletes) {
                d.get();
            }
        }
    }

    private static BenchReport.Result result(BenchTarget db, Duration firstConnect, int removed, List<Integer> ladder,
                                             List<OpStats> fills, List<BenchReport.Cell> cells, BenchReport.Race race,
                                             List<PollerRace.Result> polls, BenchReport.Cell warmUp,
                                             Map<BenchCost.Part, Double> seconds) {
        return new BenchReport.Result(db.kind(), db.name(), db.about(), firstConnect, removed, ladder,
                List.copyOf(fills), List.copyOf(cells), race, List.copyOf(polls), warmUp, new EnumMap<>(seconds));
    }

    /** Users {@code from} … {@code to - 1} of the table, ten orders each, by {@code threads} threads at once. */
    private static OpStats fill(BenchTarget db, ExecutorService pool, int threads, String base, int from, int to,
                                List<UUID> table, Set<UUID> alive) throws Exception {
        OpStats s = step(pool, threads, "create", (k, mine) -> {
            Random random = new Random(from * 31L + k);
            for (int u = from + k; u < to; u += threads) {
                for (int j = 0; j < ORDERS_PER_USER; j++) {
                    Order draft = newOrder(base + u, TYPES[random.nextInt(TYPES.length)]);
                    long t0 = System.nanoTime();
                    Order saved = db.create(draft);
                    mine.since(t0);
                    alive.add(saved.orderId());
                    table.add(saved.orderId());
                }
            }
        });
        return s;
    }

    /** One cell of the matrix: every operation as one step of {@code threads} threads. */
    private BenchReport.Cell cell(BenchTarget db, ExecutorService pool, int threads, int size, String base,
                                  boolean newest, List<UUID> table, String cellPrefix, Set<UUID> alive)
            throws Exception {
        int share = ops(threads) / threads;
        int users = table.size() / ORDERS_PER_USER;
        List<List<Order>> created = new ArrayList<>();
        for (int k = 0; k < threads; k++) {
            created.add(new ArrayList<>());
        }
        List<OpStats> ops = new ArrayList<>();
        ops.add(step(pool, threads, PING, (k, mine) -> {
            for (int i = 0; i < share; i++) {
                long t0 = System.nanoTime();
                db.ping();
                mine.since(t0);
            }
        }));
        ops.add(step(pool, threads, "create", (k, mine) -> {
            Random random = new Random(k);
            for (int i = 0; i < share; i++) {
                Order draft = newOrder(cellPrefix + k + "-" + i / ORDERS_PER_USER, TYPES[random.nextInt(TYPES.length)]);
                long t0 = System.nanoTime();
                Order saved = db.create(draft);
                mine.since(t0);
                alive.add(saved.orderId());
                created.get(k).add(saved);
            }
        }));
        ops.add(step(pool, threads, "load by id", (k, mine) -> {
            Random random = new Random(size * 31L + k);
            for (int i = 0; i < share; i++) {
                UUID id = table.get(random.nextInt(table.size()));
                long t0 = System.nanoTime();
                Order loaded = db.load(id).orElseThrow();
                mine.since(t0);
                assertEquals(1L, loaded.version());
            }
        }));
        ops.add(step(pool, threads, "update (version check)", (k, mine) -> {
            List<Order> own = created.get(k);
            for (int i = 0; i < own.size(); i++) {
                Order changed = own.get(i).withStatus(UPDATED_STATUSES[i % 3]);
                long t0 = System.nanoTime();
                Order saved = db.update(changed);
                mine.since(t0);
                assertEquals(2L, saved.version());
            }
        }));
        if (db.searches()) {
            for (int q = 0; q < SEARCHES.length; q++) {
                int query = q;
                ops.add(step(pool, threads, SEARCHES[q], (k, mine) -> {
                    Random random = new Random(size * 131L + query * 17L + k);
                    for (int i = 0; i < share; i++) {
                        searchOne(db, base + random.nextInt(users), query, mine);
                    }
                }));
            }
        }
        if (newest) {
            // one query over the whole table: a few of them, not ops(K)
            int each = Math.max(1, (NEWEST_QUERIES + threads - 1) / threads);
            ops.add(step(pool, threads, NEWEST, (k, mine) -> {
                for (int i = 0; i < each; i++) {
                    long t0 = System.nanoTime();
                    OptionalInt count = db.latestOrderPerUser(base);
                    mine.since(t0);
                    assertEquals(users, count.orElseThrow());
                }
            }));
        }
        ops.add(step(pool, threads, "delete", (k, mine) -> {
            for (Order o : created.get(k)) {
                long t0 = System.nanoTime();
                boolean deleted = db.delete(o.orderId());
                mine.since(t0);
                assertTrue(deleted);
                alive.remove(o.orderId());
            }
        }));
        return new BenchReport.Cell(size, threads, List.copyOf(ops));
    }

    static final String PING = "ping (round trip, no data)";
    private static final int WARM_UP_THREADS = 8;
    static final String NEWEST = "search: newest order per user";
    private static final int NEWEST_QUERIES = 10;

    static final String[] SEARCHES = {
            "search: lookup(user, type)", "search: orders of a user",
            "search: active orders of a user", "search: orders of an account"};

    /** One of the four searches of a user, timed into {@code s}. */
    private static void searchOne(BenchTarget db, String userId, int query, OpStats s) {
        long t0 = System.nanoTime();
        switch (query) {
            case 0 -> db.lookup(userId, OrderType.EXPRESS);
            case 1 -> {
                int n = db.byUser(userId, null).size();
                s.since(t0);
                assertEquals(ORDERS_PER_USER, n, "orders of " + userId);
                return;
            }
            case 2 -> db.byUser(userId, OrderStatus.ACTIVE).forEach(o -> assertEquals(OrderStatus.ACTIVE, o.orderStatus()));
            default -> {
                int n = db.byAccount("ACC-" + userId).size();
                s.since(t0);
                assertEquals(ORDERS_PER_USER, n, "orders of ACC-" + userId);
                return;
            }
        }
        s.since(t0);
    }

    /** What one thread does in one step: its share, timed into its own stats. */
    private interface Share {
        void run(int thread, OpStats mine) throws Exception;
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

    // ---------------------------------------------------------------- the race

    private BenchReport.Race race(BenchTarget db, String userPrefix, Set<UUID> alive) throws Exception {
        List<Integer> winners = new ArrayList<>();
        Map<String, Integer> refusals = new TreeMap<>();
        boolean versionsOk = true;
        ExecutorService pool = Executors.newFixedThreadPool(RACE_THREADS);
        try {
            for (int round = 0; round < RACE_ROUNDS; round++) {
                Order order = db.create(newOrder(userPrefix + round, OrderType.EXPRESS));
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

    private static Order newOrder(String userId, OrderType type) {
        return new Order(null, type, OrderStatus.ACTIVE, userId,
                new AccountInfo("ACC-" + userId, "main"),
                new ShippingInfo("ADDR-" + userId, "US"),
                Currency.getInstance("USD"),
                new LimitsInfo(new BigDecimal("1"), new BigDecimal("10"), new BigDecimal("5.00"),
                        new BigDecimal("100.00")),
                new AuditInfo("crud-benchmark/1.0", Instant.now(),
                        new RuntimeInfo("runner", Instant.now(), "benchmark")),
                null, null, null);
    }
}
