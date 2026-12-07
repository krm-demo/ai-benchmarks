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

    /** What one target measured in the three phases. */
    record Result(BenchTarget.Kind kind, String name, String about, Duration firstConnect,
                  int removedLeftovers, int threads, List<OpStats> sequential, List<OpStats> parallel,
                  Race race) {

        Optional<OpStats> sequential(String op) {
            return sequential.stream().filter(s -> s.op.equals(op)).findFirst();
        }

        Optional<OpStats> parallel(String op) {
            return parallel.stream().filter(s -> s.op.equals(op)).findFirst();
        }

        /** Both phases: what the run did to the database (for the cost). */
        Stream<OpStats> all() {
            return Stream.concat(sequential.stream(), parallel.stream());
        }
    }

    private final List<Result> results = new ArrayList<>();
    private final int latencyOrders;
    private final int loadOrders;
    private final int ordersPerUser;

    BenchReport(int latencyOrders, int loadOrders, int ordersPerUser) {
        this.latencyOrders = latencyOrders;
        this.loadOrders = loadOrders;
        this.ordersPerUser = ordersPerUser;
    }

    synchronized void add(Result r) {
        results.add(r);
    }

    synchronized void write(Path dir) throws IOException {
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("summary.md"), markdown());
        Files.writeString(dir.resolve("results.json"), BenchResults.json(ordered(), latencyOrders, loadOrders, ordersPerUser));
    }

    /** The local targets first, then the cloud ones, each in the order they ran. */
    private List<Result> ordered() {
        List<Result> ordered = new ArrayList<>();
        results.stream().filter(r -> r.kind == BenchTarget.Kind.LOCAL).forEach(ordered::add);
        results.stream().filter(r -> r.kind == BenchTarget.Kind.CLOUD).forEach(ordered::add);
        return ordered;
    }

    synchronized String markdown() {
        List<Result> ordered = ordered();
        String region = Optional.ofNullable(System.getenv("AWS_REGION")).orElse("-");

        StringBuilder md = new StringBuilder();
        md.append("## Что тебе снится, крейсер Аврора?\n\n");
        md.append(String.format(Locale.ROOT,
                "CRUD on `Order`, %d orders per user: **one thread** on %,d orders, **in parallel** on %,d orders, "
                        + "**the race** of %d × %d updates. Cloud region: %s. Written by `CrudBenchmarkTest` at %s.%n%n",
                ordersPerUser, latencyOrders, loadOrders, CrudBenchmarkTest.RACE_ROUNDS,
                CrudBenchmarkTest.RACE_THREADS, region, Instant.now().truncatedTo(ChronoUnit.SECONDS)));

        md.append("### 1. One thread: median (p50) of one operation, ms\n\n");
        md.append("Lower is better. *local*: on the runner, for tests and games only. ")
          .append("*cloud*: the managed service, over the network from the GitHub runner.\n\n");
        table(md, ordered, Result::sequential, s -> String.format(Locale.ROOT, "%.3f", s.p(50)), false);
        md.append("\n— : the target has no such query (DynamoDB has neither `DISTINCT ON` nor window functions; ")
          .append("S3 and S3 Express have no search at all: they store and return objects by key).\n\n");

        md.append("### 2. In parallel: operations per second\n\n");
        md.append("Higher is better. Every step (all creates, then all loads, …) by all threads of the target at once, ")
          .append("each thread with its own users and its own connection. One GitHub runner (4 vCPUs) makes the load: ")
          .append("for the cloud targets this is the ceiling of *runner + network + database*, not of the database.\n\n");
        table(md, ordered, Result::parallel, s -> String.format(Locale.ROOT, "%,.0f", s.opsPerSecond()), true);
        md.append("\n#### Latency under that load: p50 / p99, ms\n\n");
        table(md, ordered, Result::parallel, s -> String.format(Locale.ROOT, "%.1f / %.1f", s.p(50), s.p(99)), true);

        md.append("\n### 3. The race: ").append(CrudBenchmarkTest.RACE_THREADS)
          .append(" threads update the same order from the same version\n\n");
        md.append("Exactly one update may win a round, and the stored version must grow by exactly one. ")
          .append("A check of the optimistic lock, not a measurement: the test fails when it does not hold.\n\n");
        md.append("| target | rounds with one winner | the others were refused with | |\n|---|--:|---|---|\n");
        for (Result r : ordered) {
            if (r.race == null) {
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

        md.append(HOW_TO_READ);
        md.append(BenchCost.markdown(ordered));

        section(md, "Local databases (on the runner)", BenchTarget.Kind.LOCAL);
        section(md, "Cloud databases", BenchTarget.Kind.CLOUD);
        return md.toString();
    }

    /** Rows: the operations; columns: the targets; a cell: {@code cell} of that operation's stats. */
    private static void table(StringBuilder md, List<Result> ordered, Function<Result, List<OpStats>> phase,
                              Function<OpStats, String> cell, boolean withThreads) {
        md.append("| operation |");
        ordered.forEach(r -> md.append(" ").append(r.kind == BenchTarget.Kind.LOCAL ? "local" : "cloud")
                .append(": ").append(r.name).append(" |"));
        md.append("\n|---|");
        ordered.forEach(r -> md.append("--:|"));
        md.append("\n");
        if (withThreads) {
            md.append("| *threads* |");
            ordered.forEach(r -> md.append(" *").append(r.threads).append("* |"));
            md.append("\n");
        }
        Set<String> ops = new LinkedHashSet<>();
        ordered.forEach(r -> phase.apply(r).forEach(s -> ops.add(s.op)));
        for (String op : ops) {
            md.append("| ").append(op).append(" |");
            for (Result r : ordered) {
                md.append(" ").append(phase.apply(r).stream().filter(s -> s.op.equals(op) && s.count() > 0)
                        .findFirst().map(cell).orElse("—")).append(" |");
            }
            md.append("\n");
        }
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
            md.append("\nOne thread:\n\n").append(OpStats.MARKDOWN_HEADER).append("\n");
            r.sequential.forEach(s -> md.append(s.markdownRow()).append("\n"));
            if (!r.parallel.isEmpty()) {
                md.append("\nIn parallel, ").append(r.threads).append(" threads:\n\n").append(OpStats.MARKDOWN_HEADER).append("\n");
                r.parallel.forEach(s -> md.append(s.markdownRow()).append("\n"));
            }
            md.append("\n");
        }
    }

    private static final String HOW_TO_READ = """
            <details><summary>What was measured and how to read it</summary>

            **The scenario**, the same on every target, in phases 1 and 2:
            0. *ping* (phase 1 only): the cheapest request (`SELECT 1`; in DynamoDB a read of a key that does not
               exist; in S3 and S3 Express a HEAD of a key that does not exist; in MongoDB the `ping` command):
               the round trip alone. Every other line minus *ping* is the database itself;
            1. *create*: N new orders, ten per user, of random types;
            2. *load by id*: each of them;
            3. *update (version check)*: each of them, with optimistic locking (the stored version must match);
            4. per user (not on S3): *lookup(user, type)* (the newest order of a type that is not cancelled),
               *orders of a user*, *active orders of a user*, *orders of a DDA account*;
            5. *newest order per user* (phase 1 only): one query over all users, ten times: `DISTINCT ON` in
               Postgres, `ROW_NUMBER() OVER (PARTITION BY …)` in H2 and MySQL, which have no `DISTINCT ON`,
               `$sort` + `$group` with `$first` in MongoDB;
            6. *delete*: each of them.

            **Phase 1, one thread**: one operation at a time, the latency of a single request.
            **Phase 2, in parallel**: each step by all threads of the target at once; *ops/s* is the count
            divided by the time on the clock from the first to the last operation of the step. The threads
            suit the target: 8–16 for the local ones (they share the runner's 4 vCPUs with the test), 64 for
            Aurora PostgreSQL and MongoDB Atlas, 50 for Aurora MySQL (it allows about a hundred connections at
            2 ACU), 100 for DynamoDB, S3 and S3 Express (only the network limits them). Each thread has its own
            connection: a JDBC pool of that size, the driver's pool (MongoDB), the SDK's HTTP pool.
            **Phase 3, the race**: a new order, then all threads at the same moment update it from version 1.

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

            **The columns**
            - *count*: how many operations; *time, s*: on the clock (one thread: the operations added up);
            - *ops/s*: count / time;
            - *p50* (median): half of the operations were faster than this;
            - *p95*: 95 of 100 were faster, 1 in 20 was slower; *p99*: 1 in 100 was slower;
            - *max*: the slowest one, usually among the first (JIT warm-up, caches, a database waking up).

            The cloud numbers include the round trip from the GitHub runner (Azure) to AWS. Where
            the runner is changes from run to run, and with it *ping*: compare the cloud lines
            with the *ping* of the same run. The local targets cost nothing and need no network, but
            only the embedded Postgres runs the same code as Aurora (JSONB, the Flyway migrations);
            H2 and DynamoDB need their own table and queries; MySQL and MongoDB keep the shape of
            the Postgres row, with their own queries.

            </details>

            """;
}
