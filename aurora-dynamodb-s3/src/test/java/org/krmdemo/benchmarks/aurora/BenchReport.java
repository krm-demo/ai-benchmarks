package org.krmdemo.benchmarks.aurora;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The report of {@link CrudBenchmarkTest}: {@code target/benchmark/summary.md}. It explains
 * itself (what was measured and how to read the numbers), so the workflow only shows the file.
 */
final class BenchReport {

    /** The race of one target: how many updates won in every round, and how the others were refused. */
    record Race(int rounds, int threads, List<Integer> winners, Map<String, Integer> refusals, boolean versionsOk) {

        /** Exactly one winner in every round, and the version grew by exactly one. */
        boolean ok() {
            return versionsOk && winners.stream().allMatch(w -> w == 1);
        }

        long roundsWithOneWinner() {
            return winners.stream().filter(w -> w == 1).count();
        }
    }

    /** One cell of the matrix: every operation on a table of {@code tableSize} orders by {@code threads} threads. */
    record Cell(int tableSize, int threads, List<OpStats> ops) {

        Optional<OpStats> op(String name) {
            return ops.stream().filter(s -> s.op.equals(name) && s.count() > 0).findFirst();
        }
    }

    /** What one target measured: the fills of the table, the cells, the race, the pollers. */
    record Result(BenchTarget.Kind kind, String name, String about, Duration firstConnect,
                  int removedLeftovers, List<Integer> threads, List<OpStats> fills, List<Cell> cells,
                  Race race, List<PollerRace.Result> polls) {

        Optional<Cell> cell(int tableSize, int k) {
            return cells.stream().filter(c -> c.tableSize == tableSize && c.threads == k).findFirst();
        }

        List<Integer> sizes() {
            return cells.stream().map(Cell::tableSize).distinct().sorted().toList();
        }

        int largest() {
            List<Integer> s = sizes();
            return s.isEmpty() ? 0 : s.get(s.size() - 1);
        }

        /** The operations of one kind in all cells of a size, in the order of the threads. */
        List<OpStats> row(int tableSize, String op) {
            return cells.stream().filter(c -> c.tableSize == tableSize).map(c -> c.op(op)).flatMap(Optional::stream).toList();
        }

        /** Everything the run did to the database (for the cost). */
        Stream<OpStats> all() {
            return Stream.concat(fills.stream(), cells.stream().flatMap(c -> c.ops.stream()));
        }
    }

    private final List<Result> results = new ArrayList<>();

    /** Adds the result of a target, or replaces the earlier one of the same target (written after every cell). */
    synchronized void put(Result r) {
        results.removeIf(x -> x.name.equals(r.name));
        results.add(r);
    }

    synchronized void write(Path dir) throws IOException {
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("summary.md"), markdown());
        Files.writeString(dir.resolve("results.json"), BenchResults.json(ordered()));
    }

    /** The local targets first, then the cloud ones, each in the order they ran. */
    private List<Result> ordered() {
        List<Result> ordered = new ArrayList<>();
        results.stream().filter(r -> r.kind == BenchTarget.Kind.LOCAL).forEach(ordered::add);
        results.stream().filter(r -> r.kind == BenchTarget.Kind.CLOUD).forEach(ordered::add);
        return ordered;
    }

    /** All operations that some target measured, in the order of the scenario. */
    private static List<String> ops(List<Result> rs) {
        Set<String> ops = new LinkedHashSet<>();
        rs.forEach(r -> r.cells.forEach(c -> c.ops.forEach(s -> ops.add(s.op))));
        return List.copyOf(ops);
    }

    synchronized String markdown() {
        List<Result> ordered = ordered();
        String region = Optional.ofNullable(System.getenv("AWS_REGION")).orElse("-");
        List<String> ops = ops(ordered);

        StringBuilder md = new StringBuilder();
        md.append("## Что тебе снится, крейсер Аврора?\n\n");
        md.append(String.format(Locale.ROOT,
                "CRUD on `Order` (%d orders per user) as a matrix of **table size × threads**: tables of %s orders, "
                        + "threads %s (as many as suit the target), each operation %d–%,d times per cell; then "
                        + "**the race** of %d × %d updates. Cloud region: %s. Written by `CrudBenchmarkTest` at %s.%n%n",
                CrudBenchmarkTest.ORDERS_PER_USER,
                CrudBenchmarkTest.SIZES.stream().map(n -> String.format(Locale.ROOT, "%,d", n)).collect(Collectors.joining(" and ")),
                CrudBenchmarkTest.LADDER.stream().map(String::valueOf).collect(Collectors.joining(", ")),
                CrudBenchmarkTest.ops(1), CrudBenchmarkTest.ops(CrudBenchmarkTest.LADDER.get(CrudBenchmarkTest.LADDER.size() - 1)),
                CrudBenchmarkTest.RACE_ROUNDS, CrudBenchmarkTest.RACE_THREADS, region,
                Instant.now().truncatedTo(ChronoUnit.SECONDS)));

        md.append("### 1. Latency: one thread, median (p50) of one operation, ms\n\n");
        md.append("Lower is better. The largest table of each target, K = 1. *local*: on the runner, for tests and games only. ")
          .append("*cloud*: the managed service, over the network from the GitHub runner.\n\n");
        table(md, ordered, ops, r -> r.cell(r.largest(), 1).map(Cell::ops).orElse(List.of()),
                (r, s) -> String.format(Locale.ROOT, "%.3f", s.p(50)));
        md.append("\n— : the target has no such query (DynamoDB has neither `DISTINCT ON` nor window functions; ")
          .append("S3 and S3 Express have no search at all: they store and return objects by key).\n\n");

        md.append("#### The same above the ping: what the database itself adds, ms\n\n");
        md.append("p50 of the operation minus p50 of *ping* of the same cell: the round trip taken out. ")
          .append("Different runs see different networks; this line compares across them.\n\n");
        table(md, ordered, ops.stream().filter(o -> !o.equals(CrudBenchmarkTest.PING)).toList(),
                r -> r.cell(r.largest(), 1).map(Cell::ops).orElse(List.of()),
                (r, s) -> r.cell(r.largest(), 1).flatMap(c -> c.op(CrudBenchmarkTest.PING))
                        .map(p -> String.format(Locale.ROOT, "%+.1f", s.p(50) - p.p(50))).orElse("?"));

        md.append("\n### 2. Throughput: the most operations per second, at how many threads, and the speedup\n\n");
        md.append("Higher is better. The largest table of each target; *ops/s @K (S×)*: the best cell of the row, its ")
          .append("threads K, and its speedup S = ops/s(K) ÷ ops/s(1). S close to K: the target served the threads ")
          .append("in parallel as if each were alone. The *ping* row is the ceiling that the network alone allows.\n\n");
        table(md, ordered, ops, r -> best(r, r.largest()), (r, s) -> {
            double one = r.row(r.largest(), s.op).stream().findFirst().map(OpStats::opsPerSecond).orElse(0.0);
            int k = threadsOf(r, r.largest(), s);
            return String.format(Locale.ROOT, "%,.0f @%d (%.0f×)", s.opsPerSecond(), k, one == 0 ? 0 : s.opsPerSecond() / one);
        });

        md.append("\n### 3. Each target: operations per second by threads (speedup)\n\n");
        md.append("The largest table. A row that stops growing has met its limit: the database, the connections, ")
          .append("or the runner (4 vCPUs) that makes the load.\n\n");
        for (Result r : ordered) {
            md.append("#### ").append(r.name).append(String.format(Locale.ROOT, " — %,d orders%n%n", r.largest()));
            matrix(md, r, r.largest(), (one, s) -> one == null || s == one
                    ? String.format(Locale.ROOT, "%,.0f", s.opsPerSecond())
                    : String.format(Locale.ROOT, "%,.0f (%.1f×)", s.opsPerSecond(), s.opsPerSecond() / one.opsPerSecond()));
        }

        md.append("### 4. The race: ").append(CrudBenchmarkTest.RACE_THREADS)
          .append(" threads update the same order from the same version\n\n");
        md.append("Exactly one update may win a round, and the stored version must grow by exactly one. ")
          .append("A check of the optimistic lock, not a measurement: the test fails when it does not hold.\n\n");
        md.append("| target | rounds with one winner | the others were refused with | |\n|---|--:|---|---|\n");
        for (Result r : ordered) {
            if (r.race == null) {
                md.append("| ").append(r.name).append(" | — | (did not get that far) | |\n");
                continue;
            }
            md.append("| ").append(r.name).append(" | ")
              .append(r.race.roundsWithOneWinner()).append(" of ").append(r.race.rounds).append(" | ")
              .append(r.race.refusals.entrySet().stream()
                      .map(e -> String.format(Locale.ROOT, "`%s` × %d", e.getKey(), e.getValue()))
                      .collect(Collectors.joining(", ")))
              .append(" | ").append(r.race.ok() ? "✅" : "❌ " + r.race.winners + (r.race.versionsOk ? "" : ", version"))
              .append(" |\n");
        }
        md.append("\n");

        pollers(md, ordered);
        md.append(HOW_TO_READ);
        md.append(BenchCost.markdown(ordered));

        section(md, "Local databases (on the runner)", BenchTarget.Kind.LOCAL);
        section(md, "Cloud databases", BenchTarget.Kind.CLOUD);
        return md.toString();
    }

    private static void pollers(StringBuilder md, List<Result> ordered) {
        md.append("### 5. The pollers: a full table of orders, emptied by all pollers at once\n\n");
        md.append(String.format(Locale.ROOT, "Every order is ready when they start, and each may be taken by one poller only. "
                + "Higher is better: *orders/s*, of one poller alone and of all together; S is the speedup. "
                + "*Orders per poll*: what one request can hand out, %d at most. *Lost*: attempts to take an order "
                + "that another poller already had. The test fails when an order is taken twice or gets lost.%n%n", PollerRace.BATCH));
        md.append("| target | how an order is taken | pollers | one alone, orders/s | all, orders/s (S×) | orders per poll "
                + "| poll p50 / p99, ms | lost | the table was empty after | each order once |\n");
        md.append("|---|---|--:|--:|--:|--:|--:|--:|--:|---|\n");
        for (Result r : ordered) {
            if (r.polls.isEmpty()) {
                md.append("| ").append(r.name).append(" | (did not get that far) | | | | | | | | |\n");
            }
            for (PollerRace.Result p : r.polls) {
                md.append(String.format(Locale.ROOT, "| %s | %s | %d | %,.0f | %,.0f (%.1f×) | %.1f | %.1f / %.1f | %,d | %s | %s |%n",
                        r.name, p.how(), p.pollers(), p.alonePerSecond(), p.perSecond(),
                        p.alonePerSecond() == 0 ? 0 : p.perSecond() / p.alonePerSecond(), p.perPoll(),
                        p.polls().p(50), p.polls().p(99), p.lost(),
                        p.stopped() ? String.format(Locale.ROOT, "stopped at %.0f s, %,d of %,d taken", p.seconds(), p.orders(), p.table())
                                : String.format(Locale.ROOT, "%.2f s", p.seconds()),
                        p.ok() ? "✅" : "❌ " + p.twice() + " twice, " + p.missing() + " lost"));
            }
        }
        md.append("\n");
    }

    /** The best cell of every operation on a table size: the most ops/s. */
    private static List<OpStats> best(Result r, int size) {
        List<OpStats> best = new ArrayList<>();
        for (String op : ops(List.of(r))) {
            r.row(size, op).stream().max(java.util.Comparator.comparingDouble(OpStats::opsPerSecond)).ifPresent(best::add);
        }
        return best;
    }

    private static int threadsOf(Result r, int size, OpStats s) {
        return r.cells.stream().filter(c -> c.tableSize == size && c.ops.contains(s)).mapToInt(Cell::threads).findFirst().orElse(0);
    }

    /** Rows: the operations; columns: the targets; a cell: {@code cell} of that operation's stats. */
    private static void table(StringBuilder md, List<Result> ordered, List<String> ops,
                              Function<Result, List<OpStats>> stats, BiFunction<Result, OpStats, String> cell) {
        md.append("| operation |");
        ordered.forEach(r -> md.append(" ").append(r.kind == BenchTarget.Kind.LOCAL ? "local" : "cloud")
                .append(": ").append(r.name).append(" |"));
        md.append("\n|---|");
        ordered.forEach(r -> md.append("--:|"));
        md.append("\n");
        for (String op : ops) {
            md.append("| ").append(op).append(" |");
            for (Result r : ordered) {
                md.append(" ").append(stats.apply(r).stream().filter(s -> s.op.equals(op) && s.count() > 0)
                        .findFirst().map(s -> cell.apply(r, s)).orElse("—")).append(" |");
            }
            md.append("\n");
        }
    }

    /** Rows: the operations; columns: the threads; a cell: {@code cell(the K = 1 stats, these stats)}. */
    private static void matrix(StringBuilder md, Result r, int size, BiFunction<OpStats, OpStats, String> cell) {
        List<Cell> cells = r.cells.stream().filter(c -> c.tableSize == size).toList();
        md.append("| operation |");
        cells.forEach(c -> md.append(" K=").append(c.threads).append(" |"));
        md.append("\n|---|");
        cells.forEach(c -> md.append("--:|"));
        md.append("\n");
        for (String op : ops(List.of(r))) {
            OpStats one = cells.isEmpty() || cells.get(0).threads != 1 ? null : cells.get(0).op(op).orElse(null);
            md.append("| ").append(op).append(" |");
            for (Cell c : cells) {
                md.append(" ").append(c.op(op).map(s -> cell.apply(one, s)).orElse("—")).append(" |");
            }
            md.append("\n");
        }
        md.append("\n");
    }

    private void section(StringBuilder md, String title, BenchTarget.Kind kind) {
        List<Result> rs = results.stream().filter(r -> r.kind == kind).toList();
        if (rs.isEmpty()) {
            return;
        }
        md.append("### ").append(title).append("\n\n");
        for (Result r : rs) {
            md.append("#### ").append(r.name).append("\n\n");
            md.append("- ").append(r.about).append("\n");
            if (r.firstConnect != null) {
                md.append(String.format(Locale.ROOT, "- start / first connection: %.1f s%n", r.firstConnect.toMillis() / 1000.0));
            }
            if (r.removedLeftovers > 0) {
                md.append("- removed ").append(r.removedLeftovers).append(" orders left by an earlier run\n");
            }
            List<Integer> sizes = r.sizes();
            for (int i = 0; i < r.fills.size() && i < sizes.size(); i++) {
                OpStats f = r.fills.get(i);
                md.append(String.format(Locale.ROOT, "- filled to %,d orders: %,d creates in %.1f s, %,.0f ops/s with %d threads%n",
                        sizes.get(i), f.count(), f.wallSeconds(), f.opsPerSecond(), r.threads.get(r.threads.size() - 1)));
            }
            md.append("\n");
            for (int size : sizes) {
                md.append(String.format(Locale.ROOT, "%,d orders, operations per second (speedup):%n%n", size));
                matrix(md, r, size, (one, s) -> one == null || s == one
                        ? String.format(Locale.ROOT, "%,.0f", s.opsPerSecond())
                        : String.format(Locale.ROOT, "%,.0f (%.1f×)", s.opsPerSecond(), s.opsPerSecond() / one.opsPerSecond()));
                md.append(String.format(Locale.ROOT, "%,d orders, latency p50 / p99, ms:%n%n", size));
                matrix(md, r, size, (one, s) -> String.format(Locale.ROOT, "%.1f / %.1f", s.p(50), s.p(99)));
            }
        }
    }

    private static final String HOW_TO_READ = """
            <details><summary>What was measured and how to read it</summary>

            **The scenario**, the same on every target. The table is filled to each size in turn (ten
            orders per user), then `ANALYZE` brings the statistics of the query planner up to date (the
            SQL targets; autovacuum would do it a little later by itself). Then a **cell** for every number
            of threads K, each operation as one step of K threads that start together:
            0. *ping*: the cheapest request (`SELECT 1`; in DynamoDB a read of a key that does not exist;
               in S3 and S3 Express a HEAD of a key that does not exist; in MongoDB the `ping` command,
               in Firestore `hello`):
               the round trip alone. Every other line minus *ping* is the database itself;
            1. *create*: new orders, ten per user, of random types (the cell's own users);
            2. *load by id*: random orders of the table;
            3. *update (version check)*: the orders that this cell created, with optimistic locking
               (the stored version must match);
            4. random users of the table (not on S3): *lookup(user, type)* (the newest order of a type
               that is not cancelled), *orders of a user*, *active orders of a user*, *orders of an account*;
            5. *newest order per user*: one query over all users of the table, ten times per cell:
               `DISTINCT ON` in Postgres, `ROW_NUMBER() OVER (PARTITION BY …)` in H2 and MySQL,
               `$sort` + `$group` with `$first` in MongoDB and Firestore, `ANY_VALUE(… HAVING MAX …)` in Spanner;
            6. *delete*: the orders that this cell created, so the table keeps its size.

            **Warm-up**: before the first cell, one cell of 8 threads that is not counted (JIT, connection
            pools, caches, a database that has just woken up).
            **How many**: each operation max(100, 20 × K) times per cell, shared out evenly among the K
            threads (*newest order per user*: ten). **Threads**: up to 32 for the local targets (they share
            the runner's 4 vCPUs with the test), 128 for Aurora PostgreSQL, 64 for Aurora MySQL (about a
            hundred connections at 2 ACU), 100 for MongoDB Atlas, Firestore and Spanner, 256 for DynamoDB, S3 and S3 Express (only
            the network limits them). Each thread has its own connection: a JDBC pool of that size, the
            driver's pool (MongoDB), the SDK's HTTP pool.

            **Latency and throughput.** K = 1 gives the latency of one request; *ops/s* is the count of a
            step divided by its time on the clock, from the first operation to the last. *Speedup*
            S(K) = ops/s(K) ÷ ops/s(1); *parallel efficiency* S(K) ÷ K. While the database keeps up,
            K threads that each wait a round trip T give K ÷ T operations per second (Little's law), the
            latency stays as it was and S ≈ K. Where S stops growing and p99 goes up, the target, its
            connections, or the runner that makes the load has reached its limit.

            **The race**: a new order, then 16 threads at the same moment update it from version 1.

            **The pollers** come last, when the table is full and every order in it is ready. First one poller
            alone takes a tenth of it (for 3 seconds at most), then all of them at once take the rest, as many
            as the target has threads, each with its own connection. To *take* an order is to delete it and get
            it back in one atomic step. SQL targets hand out ten orders per request and let a
            poller pass the rows that another one holds (`SKIP LOCKED`); their second line is the same without
            `SKIP LOCKED`: each poller waits for the rows of the one before it. MongoDB and Firestore take one order
            per request. DynamoDB, S3 and Spanner can only refuse a poller that comes too late, so each poller
            starts with its own share of the table and then helps the others.
            The time is from the start to the last order.

            **S3** stores each order as one JSON object (`orders/<id>.json`): `{"version": n, "order": …}`,
            the version and the timestamps also in its metadata. The version has to be *in the body*:
            the ETag of S3 Standard is the MD5 of the body, and an update that writes the same order
            again (ACTIVE → ACTIVE) would keep the ETag, so a second update from that ETag would win
            too. The race of this benchmark found it, when the version was only metadata. *create* is a PUT with `If-None-Match: *`, *update* a PUT with
            `If-Match: <ETag>` (S3 itself refuses it when the object changed: the optimistic lock),
            *delete* one DELETE (S3 answers the same whether the key was there or not). Every
            request is HTTPS to the S3 endpoint, and the SDK adds a checksum to every PUT.
            **S3 Express** is the same code on a directory bucket in one availability zone: the
            same requests, to a zonal endpoint, signed with a session that the SDK opens itself.

            **MySQL** (Aurora MySQL; MySQL 8.0 in Docker as its local twin) has the shape of the
            Postgres row: the envelope columns and the order as `JSON`. The searched paths of the
            JSON are virtual generated columns with the indexes of the Postgres migration. On a
            Mac, Docker runs in a VM, so the local MySQL pays a network hop that the others do not.

            **MongoDB** stores each order as one document of the shape of the Postgres row
            (`_id`, `version`, timestamps, `payload` as a sub-document), with the indexes of the
            Postgres migration on the paths inside the payload. *update* is one `updateOne`
            whose filter has both the id and the expected version (the optimistic lock).

            **Firestore** (Google's, Enterprise edition) speaks the protocol of MongoDB, so it runs the
            same code as MongoDB Atlas: the same documents, indexes and queries, the same
            driver and as many threads. Only *update* differs: its `updateOne` is sent in a transaction,
            so it is two requests, the statement and the commit. Alone, `updateOne` let up to 16 threads of 16
            win the race (2026-12-28), though one change was stored. Firestore has no cluster: every
            operation is billed by the size of what it reads and writes, as in DynamoDB. A write that
            Firestore refuses because of contention (error 112, nothing was written) is sent again, inside the
            time of its operation; how many there were stands in the line about the target.

            **Spanner** (Google's) is SQL over data that is replicated and split between machines. The
            table has the shape of the Postgres row, with generated columns and their indexes as in
            MySQL. *create* is one commit, one round trip; *update* and *delete* are a statement and a
            commit, two round trips, so they cannot be faster than twice the *ping*. It runs with 100
            processing units, a tenth of a node: where the speedup stops, that size has met its limit.

            **The numbers**
            - *p50* (median): half of the operations were faster than this;
            - *p99*: 1 in 100 was slower; the first cells also carry the warm-up (JIT, caches, a database waking up);
            - *ops/s*: the operations of a step / its time on the clock.

            The cloud numbers include the round trip from the GitHub runner (Azure) to AWS,
            for Firestore and Spanner to Google Cloud (us-east4, Northern Virginia, next to AWS us-east-1). Where
            the runner is changes from run to run, and with it *ping*: compare the cloud lines
            with the *ping* of the same run. The local targets cost nothing and need no network, but
            only the embedded Postgres runs the same code as Aurora (JSONB, the same schema.sql);
            H2 and DynamoDB need their own table and queries; MySQL and MongoDB keep the shape of
            the Postgres row, with their own queries.

            </details>

            """;
}
