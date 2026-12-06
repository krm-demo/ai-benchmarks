package org.krmdemo.benchmarks.aurora;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.krmdemo.benchmarks.aurora.model.DdaAccInfo;
import org.krmdemo.benchmarks.aurora.model.InvAccInfo;
import org.krmdemo.benchmarks.aurora.model.Order;
import org.krmdemo.benchmarks.aurora.model.AuditInfo;
import org.krmdemo.benchmarks.aurora.model.RuntimeInfo;
import org.krmdemo.benchmarks.aurora.model.ThresholdsInfo;
import org.krmdemo.benchmarks.aurora.model.OrderStatus;
import org.krmdemo.benchmarks.aurora.model.OrderType;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Currency;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * The CRUD benchmark: the same scenario on every database that this run can reach.
 *
 * <ol>
 *   <li>create {@code bench.orders} orders (10 000 by default), ten per user;</li>
 *   <li>load each of them, update each of them (optimistic locking);</li>
 *   <li>per user (not on S3, which cannot search): lookup, the user's orders, the user's active orders, the orders of the DDA account;</li>
 *   <li>the newest order of every user in one query: {@code DISTINCT ON} in Postgres, an aggregation in MongoDB;</li>
 *   <li>delete each of them.</li>
 * </ol>
 * One operation at a time over one connection: these are latencies, not throughput under load.
 *
 * <p>Every build runs it with the local targets (H2, the embedded Postgres, the embedded
 * DynamoDB, the embedded MongoDB, MySQL in Docker where there is Docker; {@code -Dbench.orders=1000} keeps that short); the {@code aurora-benchmark} workflow
 * adds the cloud ones.
 * The local targets (H2, the embedded Postgres, the embedded DynamoDB, the embedded MongoDB) always take part,
 * MySQL in Docker when Docker is there. Aurora takes part when {@code BENCH_PG_URL},
 * {@code BENCH_PG_USER} and {@code BENCH_PG_PASSWORD} are set, Aurora MySQL when {@code BENCH_MYSQL_URL},
 * {@code BENCH_MYSQL_USER} and {@code BENCH_MYSQL_PASSWORD} are set, DynamoDB when
 * {@code BENCH_DDB_TABLE} is set, S3 when {@code BENCH_S3_BUCKET} is set, S3 Express when {@code BENCH_S3X_BUCKET} is set (all with AWS credentials
 * and region in the environment), MongoDB Atlas when {@code BENCH_MONGO_URL} is set.
 *
 * <p>The test explains its own numbers: {@link BenchReport} writes
 * {@code target/benchmark/summary.md} (what was measured, how to read p50/p95/p99, the local
 * and the cloud databases apart); the workflow only shows that file on the summary page of the run.
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class CrudBenchmarkTest {

    private static final int ORDERS = Integer.getInteger("bench.orders", 10_000);
    private static final int ORDERS_PER_USER = 10;
    private static final Path REPORTS = Path.of("target", "benchmark");
    private static final OrderType[] TYPES = OrderType.values();
    private static final OrderStatus[] UPDATED_STATUSES = {OrderStatus.PAUSED, OrderStatus.ACTIVE, OrderStatus.CANCELLED};
    private static final BenchReport REPORT = new BenchReport(ORDERS, ORDERS_PER_USER);

    @AfterAll
    static void writeReport() throws IOException {
        REPORT.write(REPORTS);
        System.out.println(REPORT.markdown());
    }

    // ---------------------------------------------------------------- local: in this JVM

    @Test
    @org.junit.jupiter.api.Order(1)
    void h2() throws IOException {
        try (H2Target h2 = new H2Target()) {
            run(h2, h2.firstConnect, prefix -> 0);
        }
    }

    @Test
    @org.junit.jupiter.api.Order(2)
    void embeddedPostgres() throws IOException {
        try (PostgresTarget pg = PostgresTarget.embedded()) {
            run(pg, pg.firstConnect, pg::deleteByUserPrefix);
        }
    }

    @Test
    @org.junit.jupiter.api.Order(3)
    void embeddedDynamoDb() throws IOException {
        try (DynamoDbTarget ddb = DynamoDbTarget.embedded()) {
            run(ddb, null, prefix -> 0);
        }
    }

    @Test
    @org.junit.jupiter.api.Order(4)
    void embeddedMongo() throws IOException {
        try (MongoTarget mongo = MongoTarget.embedded()) {
            run(mongo, null, mongo::deleteByUserPrefix);
        }
    }

    /** MySQL 8.0 in Docker: the local twin of Aurora MySQL; skipped where there is no Docker. */
    @Test
    @org.junit.jupiter.api.Order(5)
    void dockerMySql() throws IOException {
        assumeTrue(org.testcontainers.DockerClientFactory.instance().isDockerAvailable(), "no Docker here");
        try (MySqlTarget mysql = MySqlTarget.docker()) {
            run(mysql, mysql.firstConnect, mysql::deleteByUserPrefix);
        }
    }

    // ---------------------------------------------------------------- cloud: AWS

    @Test
    @org.junit.jupiter.api.Order(6)
    void auroraPostgres() throws IOException {
        String url = System.getenv("BENCH_PG_URL");
        assumeTrue(url != null && !url.isBlank(), "BENCH_PG_URL is not set");
        try (PostgresTarget pg = PostgresTarget.remote("aurora-postgres", url,
                System.getenv("BENCH_PG_USER"), System.getenv("BENCH_PG_PASSWORD"), Duration.ofMinutes(3))) {
            run(pg, pg.firstConnect, pg::deleteByUserPrefix);
        }
    }

    @Test
    @org.junit.jupiter.api.Order(7)
    void auroraMySql() throws IOException {
        String url = System.getenv("BENCH_MYSQL_URL");
        assumeTrue(url != null && !url.isBlank(), "BENCH_MYSQL_URL is not set");
        try (MySqlTarget mysql = MySqlTarget.remote("aurora-mysql", url,
                System.getenv("BENCH_MYSQL_USER"), System.getenv("BENCH_MYSQL_PASSWORD"), Duration.ofMinutes(3))) {
            run(mysql, mysql.firstConnect, mysql::deleteByUserPrefix);
        }
    }

    @Test
    @org.junit.jupiter.api.Order(9)
    void dynamoDb() throws IOException {
        String table = System.getenv("BENCH_DDB_TABLE");
        assumeTrue(table != null && !table.isBlank(), "BENCH_DDB_TABLE is not set");
        try (DynamoDbTarget ddb = DynamoDbTarget.aws(table)) {
            run(ddb, null, prefix -> 0);
        }
    }

    @Test
    @org.junit.jupiter.api.Order(10)
    void s3() throws IOException {
        String bucket = System.getenv("BENCH_S3_BUCKET");
        assumeTrue(bucket != null && !bucket.isBlank(), "BENCH_S3_BUCKET is not set");
        try (S3Target s3 = S3Target.aws(bucket)) {
            run(s3, null, prefix -> 0);
        }
    }

    @Test
    @org.junit.jupiter.api.Order(11)
    void s3Express() throws IOException {
        String bucket = System.getenv("BENCH_S3X_BUCKET");
        assumeTrue(bucket != null && !bucket.isBlank(), "BENCH_S3X_BUCKET is not set");
        try (S3Target s3 = S3Target.express(bucket)) {
            run(s3, null, prefix -> 0);
        }
    }

    /** MongoDB Atlas (an M10 in AWS, paused between runs by the workflow). */
    @Test
    @org.junit.jupiter.api.Order(12)
    void mongoAtlas() throws IOException {
        String url = System.getenv("BENCH_MONGO_URL");
        assumeTrue(url != null && !url.isBlank(), "BENCH_MONGO_URL is not set");
        try (MongoTarget mongo = MongoTarget.remote("mongodb-atlas", url)) {
            run(mongo, null, mongo::deleteByUserPrefix);
        }
    }

    // ---------------------------------------------------------------- the scenario

    private interface Cleaner {
        int deleteByUserPrefix(String prefix);
    }

    private void run(BenchTarget db, Duration firstConnect, Cleaner leftovers) throws IOException {
        String prefix = "bench-" + db.name() + "-";
        int removed = leftovers.deleteByUserPrefix(prefix);
        String userPrefix = prefix + Long.toString(System.currentTimeMillis(), 36) + "-u";
        int users = Math.max(1, ORDERS / ORDERS_PER_USER);
        Random random = new Random(42);
        Set<UUID> alive = new LinkedHashSet<>();
        List<OpStats> stats = new ArrayList<>();

        try {
            OpStats ping = add(stats, "ping (round trip, no data)");
            for (int i = 0; i < Math.min(1000, ORDERS); i++) {
                long t0 = System.nanoTime();
                db.ping();
                ping.since(t0);
            }

            OpStats create = add(stats, "create");
            List<Order> orders = new ArrayList<>(ORDERS);
            for (int i = 0; i < ORDERS; i++) {
                Order draft = newOrder(userPrefix + (i % users), TYPES[random.nextInt(TYPES.length)]);
                long t0 = System.nanoTime();
                Order saved = db.create(draft);
                create.since(t0);
                alive.add(saved.orderId());
                orders.add(saved);
            }

            OpStats load = add(stats, "load by id");
            for (Order p : orders) {
                long t0 = System.nanoTime();
                Optional<Order> loaded = db.load(p.orderId());
                load.since(t0);
                assertEquals(1L, loaded.orElseThrow().version());
            }

            OpStats update = add(stats, "update (version check)");
            for (int i = 0; i < orders.size(); i++) {
                Order p = orders.get(i);
                Order changed = p.withStatus(UPDATED_STATUSES[i % 3]);
                long t0 = System.nanoTime();
                Order saved = db.update(changed);
                update.since(t0);
                assertEquals(2L, saved.version());
            }

            if (db.searches()) {
                OpStats lookup = add(stats, "search: lookup(user, type)");
                OpStats byUser = add(stats, "search: orders of a user");
                OpStats byUserActive = add(stats, "search: active orders of a user");
                OpStats byDda = add(stats, "search: orders of a DDA account");
                int found = 0;
                for (int u = 0; u < users; u++) {
                    String userId = userPrefix + u;
                    long t0 = System.nanoTime();
                    found += db.lookup(userId, OrderType.LIMIT).isPresent() ? 1 : 0;
                    lookup.since(t0);

                    t0 = System.nanoTime();
                    int all = db.byUser(userId, null).size();
                    byUser.since(t0);
                    assertEquals(Math.min(ORDERS_PER_USER, ORDERS), all, "orders of " + userId);

                    t0 = System.nanoTime();
                    db.byUser(userId, OrderStatus.ACTIVE).forEach(p -> assertEquals(OrderStatus.ACTIVE, p.orderStatus()));
                    byUserActive.since(t0);

                    t0 = System.nanoTime();
                    int dda = db.byDdaAccount("DDA-" + userId).size();
                    byDda.since(t0);
                    assertEquals(all, dda, "orders of DDA-" + userId);
                }
                assertTrue(found > 0, "lookup found nothing");
            }

            if (db.searches() && db.latestOrderPerUser(userPrefix).isPresent()) {
                OpStats distinctOn = add(stats, "search: newest order per user");
                for (int i = 0; i < 10; i++) {
                    long t0 = System.nanoTime();
                    OptionalInt n = db.latestOrderPerUser(userPrefix);
                    distinctOn.since(t0);
                    assertEquals(users, n.orElseThrow());
                }
            }

            OpStats delete = add(stats, "delete");
            for (Order p : orders) {
                long t0 = System.nanoTime();
                boolean deleted = db.delete(p.orderId());
                delete.since(t0);
                assertTrue(deleted);
                alive.remove(p.orderId());
            }
        } finally {
            for (UUID id : alive) {
                db.delete(id);
            }
            report(db, firstConnect, removed, stats);
        }
    }

    private static OpStats add(List<OpStats> stats, String op) {
        OpStats s = new OpStats(op);
        stats.add(s);
        return s;
    }

    private static void report(BenchTarget db, Duration firstConnect, int removed, List<OpStats> stats)
            throws IOException {
        REPORT.add(new BenchReport.Result(db.kind(), db.name(), db.about(), firstConnect, removed, List.copyOf(stats)));
        // after every target, not only at the end: a run that hits the job timeout still shows what it measured
        REPORT.write(REPORTS);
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
