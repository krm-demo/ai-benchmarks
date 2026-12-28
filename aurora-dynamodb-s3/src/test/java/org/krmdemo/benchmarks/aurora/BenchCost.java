package org.krmdemo.benchmarks.aurora;

import java.lang.management.ManagementFactory;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * What a run costs in the clouds: an estimate from the operations that the run actually made, for the
 * section "What this run cost" of {@link BenchReport}.
 *
 * <p>Prices: on-demand, us-east-1, from the AWS Price List API on 2026-12-04 (Firestore and Spanner: Google's
 * price pages). Other regions cost about the same or a little more. Free tiers are not subtracted.
 */
final class BenchCost {

    static final String PRICES_OF = "us-east-1 on-demand prices of 2026-12-04 and 2026-12-06 (Firestore, Spanner: Google's price pages, 2026-12-28)";

    // Aurora Serverless v2, PostgreSQL and MySQL alike (Price List API, 2026-12-06: both $0.12)
    static final double AURORA_ACU_HOUR = 0.12;
    static final double AURORA_IO_PER_MILLION = 0.20;
    static final double AURORA_STORAGE_GB_MONTH = 0.10;
    /** SecondsUntilAutoPause of infra/aurora-benchmark.yaml: Aurora stays up this long after the run. */
    static final double AURORA_IDLE_AFTER_RUN_S = 900;
    static final double PUBLIC_IPV4_HOUR = 0.005;
    static final double SECRET_MONTH = 0.40;

    // DynamoDB on demand
    static final double DDB_WRITE_PER_MILLION = 0.625;
    static final double DDB_READ_PER_MILLION = 0.125;
    /** A write touches the table and both indexes (byUser, byAccount; projection ALL): 3 write units for an item up to 1 KB. */
    static final int DDB_WRU_PER_WRITE = 3;
    /** A query returns ten orders (about 10 KB), eventually consistent: 3 × 4 KB / 2. */
    static final double DDB_RRU_PER_QUERY = 1.5;
    /** The pollers find an order by a strongly consistent scan: 4 KB to a unit. */
    static final double DDB_RRU_PER_SCANNED = 0.25;

    // S3 Standard
    static final double S3_PUT_PER_THOUSAND = 0.005;
    static final double S3_GET_PER_THOUSAND = 0.0004;

    // S3 Express One Zone (Price List API, 2026-12-06)
    static final double S3X_PUT_PER_THOUSAND = 0.00113;
    static final double S3X_GET_PER_THOUSAND = 0.00003;
    static final double S3X_UPLOAD_PER_GB = 0.0032;
    /** About the size of an order as JSON. */
    static final double ORDER_KB = 0.5;

    // MongoDB Atlas M10 on AWS, us-east-1 (the Atlas price list, 2026-12-07): created for the run, deleted after it
    static final double ATLAS_M10_HOUR = 0.08;
    /** From the request to a ready cluster: paid too. */
    static final double ATLAS_START_S = 600;

    // Firestore, Enterprise edition (cloud.google.com/firestore/enterprise/pricing, 2026-12-28): the default
    // prices; the page has no table of read and write units by region
    static final double FIRESTORE_READ_PER_MILLION = 0.05;
    static final double FIRESTORE_WRITE_PER_MILLION = 0.26;
    /** A write unit is 1 KiB: one for the order, one for its entry in each of the four indexes. */
    static final int FIRESTORE_WU_PER_WRITE = 1 + MongoTarget.INDEXES.size();
    /** The order, and its old and new entries in the index on the status. */
    static final int FIRESTORE_WU_PER_UPDATE = 3;
    /** A read unit is 4 KiB: one for the index, one for each of the ten orders that it leads to. */
    static final int FIRESTORE_RU_PER_SEARCH = 1 + CrudBenchmarkTest.ORDERS_PER_USER;
    /** An order as Firestore stores it, with its envelope and the names of its fields. */
    static final double FIRESTORE_ORDER_KB = 0.8;

    // Spanner, Standard edition, one region (cloud.google.com/spanner/pricing, 2026-12-28): 100 processing units,
    // the least there is; paid by the minute after the first hour, from its creation to its deletion
    static final double SPANNER_100_PU_HOUR = 0.09;
    /** From its creation, just before the tests, to their start, and from their end to its deletion. */
    static final double SPANNER_AROUND_S = 180;

    /** Aurora clusters of the stack: each has a public IPv4 address and a password in Secrets Manager. */
    static final int AURORA_CLUSTERS = 2;

    private BenchCost() {
    }

    /** The Markdown section; empty when no cloud target ran. */
    static String markdown(List<BenchReport.Result> results) {
        List<BenchReport.Result> cloud = results.stream().filter(r -> r.kind() == BenchTarget.Kind.CLOUD).toList();
        if (cloud.isEmpty()) {
            return "";
        }
        StringBuilder md = new StringBuilder();
        md.append("### What this run cost in the clouds (estimate)\n\n");
        md.append("Worked out from the operations above, at ").append(PRICES_OF)
          .append(". The local targets cost nothing.\n\n");
        md.append("| target | what is paid | this run, $ |\n|---|---|--:|\n");
        double total = 0;
        for (BenchReport.Result r : cloud) {
            switch (r.name()) {
                case "aurora-postgres", "aurora-mysql" -> total += aurora(r, md);
                case "dynamodb" -> total += dynamoDb(r, md);
                case "s3" -> total += s3(r, md);
                case "s3-express" -> total += s3Express(r, md);
                case "mongodb-atlas" -> total += atlas(r, md);
                case "firestore" -> total += firestore(r, md);
                case "spanner" -> total += spanner(r, md);
                default -> md.append("| ").append(r.name()).append(" | (no estimate) | — |\n");
            }
        }
        md.append(String.format(Locale.ROOT, "| **total** | | **%.2f** |%n%n", total));
        md.append(String.format(Locale.ROOT, """
                **Paid every month while the stack `aurora-benchmark` exists, with or without runs:** \
                about $%.2f — for each of the two Aurora clusters (PostgreSQL, MySQL) its public \
                IPv4 address ($%.3f an hour) and its password in Secrets Manager ($%.2f), and \
                Aurora storage ($%.2f per GB-month, a few cents here). DynamoDB and the two S3 \
                buckets cost nothing idle, and neither does Firestore: the benchmark deletes what it wrote. The workflow **aurora** → `down` deletes everything and stops these \
                costs; the next run of **aurora-benchmark** creates it again (about 10 minutes).

                A run of the same code against the same AWS services gives about the same numbers: \
                run it again when something changes (the code, the region, instance sizes, an AWS \
                release), not to see the same table twice.

                """, AURORA_CLUSTERS * (PUBLIC_IPV4_HOUR * 730 + SECRET_MONTH), PUBLIC_IPV4_HOUR, SECRET_MONTH,
                AURORA_STORAGE_GB_MONTH));
        return md.toString();
    }

    /** The estimate for one target (the upper end of a range), or empty for a target without prices (local). */
    static java.util.OptionalDouble estimate(BenchReport.Result r) {
        StringBuilder ignored = new StringBuilder();
        return switch (r.name()) {
            case "aurora-postgres", "aurora-mysql" -> java.util.OptionalDouble.of(aurora(r, ignored));
            case "dynamodb" -> java.util.OptionalDouble.of(dynamoDb(r, ignored));
            case "s3" -> java.util.OptionalDouble.of(s3(r, ignored));
            case "s3-express" -> java.util.OptionalDouble.of(s3Express(r, ignored));
            case "mongodb-atlas" -> java.util.OptionalDouble.of(atlas(r, ignored));
            case "firestore" -> java.util.OptionalDouble.of(firestore(r, ignored));
            case "spanner" -> java.util.OptionalDouble.of(spanner(r, ignored));
            default -> java.util.OptionalDouble.empty();
        };
    }

    /** Capacity while the run lasts plus the idle minutes before it pauses; a range of 0.5 to 2 ACU. */
    private static double aurora(BenchReport.Result r, StringBuilder md) {
        double seconds = seconds(r) + AURORA_IDLE_AFTER_RUN_S
                + Optional.ofNullable(r.firstConnect()).map(d -> d.toMillis() / 1000.0).orElse(0.0);
        double hours = seconds / 3600;
        double low = 0.5 * hours * AURORA_ACU_HOUR;
        double high = 2 * hours * AURORA_ACU_HOUR;
        row(md, r.name(), String.format(Locale.ROOT,
                "0.5–2 ACU × %.0f min (the run, then %d idle minutes until it pauses) at $%.2f per ACU-hour; "
                        + "I/O ($%.2f per million) adds a few cents at most",
                seconds / 60, (int) (AURORA_IDLE_AFTER_RUN_S / 60), AURORA_ACU_HOUR, AURORA_IO_PER_MILLION),
                String.format(Locale.ROOT, "%.2f–%.2f", low, high));
        return high;
    }

    private static double dynamoDb(BenchReport.Result r, StringBuilder md) {
        long writes = count(r, "create") + count(r, "update (version check)") + count(r, "delete");
        long wru = (writes + polled(r)) * DDB_WRU_PER_WRITE + pollsLost(r);       // a delete of nothing is 1 unit
        double rru = count(r, "ping (round trip, no data)")            // strongly consistent: 1 unit even for a missing key
                + count(r, "load by id") * 0.5                       // eventually consistent, up to 4 KB
                + searches(r) * DDB_RRU_PER_QUERY
                + polled(r) * DDB_RRU_PER_SCANNED + looks(r);
        double cost = wru * DDB_WRITE_PER_MILLION / 1e6 + rru * DDB_READ_PER_MILLION / 1e6;
        row(md, r.name(), String.format(Locale.ROOT,
                "%,d writes × %d write units (table + 2 indexes) at $%.3f per million, the orders that the pollers took among them; "
                        + "%,.0f read units at $%.3f per million. "
                        + "Twice as much if an order is over 1 KB",
                writes + polled(r), DDB_WRU_PER_WRITE, DDB_WRITE_PER_MILLION, rru, DDB_READ_PER_MILLION),
                String.format(Locale.ROOT, "%.3f", cost));
        return cost;
    }

    private static double s3(BenchReport.Result r, StringBuilder md) {
        long puts = count(r, "create") + count(r, "update (version check)") + looks(r);
        long gets = count(r, "load by id") + count(r, "ping (round trip, no data)") + polled(r) + pollsLost(r);
        double cost = puts * S3_PUT_PER_THOUSAND / 1000 + gets * S3_GET_PER_THOUSAND / 1000;
        row(md, r.name(), String.format(Locale.ROOT,
                "%,d PUTs (and LISTs of the pollers) at $%.3f per 1 000; %,d GET/HEADs at $%.4f per 1 000; DELETEs are free. "
                        + "PUTs are most of it: 10 000 orders ≈ $0.10",
                puts, S3_PUT_PER_THOUSAND, gets, S3_GET_PER_THOUSAND),
                String.format(Locale.ROOT, "%.3f", cost));
        return cost;
    }

    private static double s3Express(BenchReport.Result r, StringBuilder md) {
        long puts = count(r, "create") + count(r, "update (version check)") + looks(r);
        long gets = count(r, "load by id") + count(r, "ping (round trip, no data)") + polled(r) + pollsLost(r);
        double cost = puts * S3X_PUT_PER_THOUSAND / 1000 + gets * S3X_GET_PER_THOUSAND / 1000
                + puts * ORDER_KB / 1024 / 1024 * S3X_UPLOAD_PER_GB;
        row(md, r.name(), String.format(Locale.ROOT,
                "%,d PUTs (and LISTs of the pollers) at $%.5f per 1 000; %,d GET/HEADs at $%.5f per 1 000; $%.4f per GB uploaded; "
                        + "DELETEs are free. About a quarter of S3 Standard",
                puts, S3X_PUT_PER_THOUSAND, gets, S3X_GET_PER_THOUSAND, S3X_UPLOAD_PER_GB),
                String.format(Locale.ROOT, "%.3f", cost));
        return cost;
    }

    /**
     * The cluster lives as long as the job: asked for before the build, ready about 10 minutes later
     * (when the tests start), deleted after every target. So: those minutes plus the whole test run
     * up to now (the uptime of this JVM), not only the seconds of the Atlas target itself.
     */
    private static double atlas(BenchReport.Result r, StringBuilder md) {
        double testSeconds = Math.max(seconds(r), ManagementFactory.getRuntimeMXBean().getUptime() / 1000.0);
        double hours = (ATLAS_START_S + testSeconds) / 3600;
        double low = hours * ATLAS_M10_HOUR;
        double high = Math.max(1, Math.ceil(hours)) * ATLAS_M10_HOUR;
        row(md, r.name(), String.format(Locale.ROOT,
                "an M10 (3 nodes, 2 vCPU, 2 GB) at $%.2f an hour for the whole job (%.0f min): asked for at its start, "
                        + "deleted at its end; Atlas bills by the hour; nothing between runs",
                ATLAS_M10_HOUR, hours * 60), String.format(Locale.ROOT, "%.2f–%.2f", low, high));
        return high;
    }

    /**
     * Every operation is billed: writes and deletes by the order and its index entries, reads by the
     * data read. A range, because of the newest order per user, which reads the whole table: by
     * a scan (many orders to a read unit) or through an index (at least one read unit for each).
     */
    private static double firestore(BenchReport.Result r, StringBuilder md) {
        long creates = count(r, "create");
        long updates = count(r, "update (version check)");
        long wu = 2 * creates * FIRESTORE_WU_PER_WRITE + updates * FIRESTORE_WU_PER_UPDATE;     // every order is deleted again
        long ru = count(r, "load by id") + updates + creates + polled(r) + pollsLost(r)
                + (searches(r) - count(r, CrudBenchmarkTest.NEWEST)) * FIRESTORE_RU_PER_SEARCH;
        long tables = r.cells().stream().mapToLong(c -> c.op(CrudBenchmarkTest.NEWEST)
                .map(s -> (long) s.count() * c.tableSize()).orElse(0L)).sum();
        double low = firestoreUsd(wu, ru + tables * FIRESTORE_ORDER_KB / 4);
        double high = firestoreUsd(wu, ru + tables);
        row(md, r.name(), String.format(Locale.ROOT,
                "%,d write units (%d for a create or a delete, %d for an update) at $%.2f per million; %,.0f–%,d read units "
                        + "at $%.2f per million, most of them for the newest order per user; nothing between runs",
                wu, FIRESTORE_WU_PER_WRITE, FIRESTORE_WU_PER_UPDATE, FIRESTORE_WRITE_PER_MILLION,
                ru + tables * FIRESTORE_ORDER_KB / 4, ru + tables, FIRESTORE_READ_PER_MILLION),
                String.format(Locale.ROOT, "%.3f–%.3f", low, high));
        return high;
    }

    private static double firestoreUsd(double writeUnits, double readUnits) {
        return (writeUnits * FIRESTORE_WRITE_PER_MILLION + readUnits * FIRESTORE_READ_PER_MILLION) / 1e6;
    }

    /** The instance lives as long as the tests of every target, not only its own. */
    private static double spanner(BenchReport.Result r, StringBuilder md) {
        double testSeconds = Math.max(seconds(r), ManagementFactory.getRuntimeMXBean().getUptime() / 1000.0);
        double hours = Math.max(1, (testSeconds + SPANNER_AROUND_S) / 3600);
        double cost = hours * SPANNER_100_PU_HOUR;
        row(md, r.name(), String.format(Locale.ROOT,
                "100 processing units at $%.2f an hour for %.0f min (one hour at least): created just before the tests, "
                        + "deleted after them; nothing between runs", SPANNER_100_PU_HOUR, hours * 60),
                String.format(Locale.ROOT, "%.2f", cost));
        return cost;
    }

    private static void row(StringBuilder md, String target, String what, String cost) {
        md.append("| ").append(target).append(" | ").append(what).append(" | ").append(cost).append(" |\n");
    }

    /** The operations of both phases, and of the race (one create, load and delete, many updates per round). */
    private static long count(BenchReport.Result r, String op) {
        long n = r.all().filter(s -> s.op.equals(op)).mapToLong(OpStats::count).sum();
        BenchReport.Race race = r.race();
        if (race != null) {
            n += switch (op) {
                case "create", "load by id", "delete" -> race.rounds();
                case "update (version check)" -> (long) race.rounds() * race.threads();
                default -> 0;
            };
        }
        return n;
    }

    /** Every search is one query on an index (lookup is a byUser query, picked in memory). */
    private static long searches(BenchReport.Result r) {
        return r.all().filter(s -> s.op.startsWith("search:")).mapToLong(OpStats::count).sum();
    }

    /** How long the target was busy: the operations of one thread added up, the parallel steps on the clock. */
    private static double seconds(BenchReport.Result r) {
        return r.all().mapToDouble(OpStats::wallSeconds).sum()
                + r.polls().stream().mapToDouble(p -> p.aloneSeconds() + p.seconds()).sum();
    }

    /** Orders that the pollers took. */
    private static long polled(BenchReport.Result r) {
        return r.polls().stream().mapToLong(PollerRace.Result::taken).sum();
    }

    /** Requests of the pollers for an order that another one had taken. */
    private static long pollsLost(BenchReport.Result r) {
        return r.polls().stream().mapToLong(PollerRace.Result::lost).sum();
    }

    /** Requests of the pollers that only looked for candidates (scans, lists). */
    private static long looks(BenchReport.Result r) {
        return r.polls().stream().mapToLong(PollerRace.Result::looks).sum();
    }
}
