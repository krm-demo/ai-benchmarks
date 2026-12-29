package org.krmdemo.benchmarks.aurora;

import java.lang.management.ManagementFactory;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;

/**
 * What a run costs in the clouds, and which part of the run: an estimate from the operations that the run
 * actually made and the time that it took, for the section "What this run cost" of {@link BenchReport} and
 * for {@code results.json}.
 *
 * <p>A storage that bills requests (DynamoDB, S3, Firestore) is split by the requests of each part. Aurora bills
 * its capacity by the second, so it is split by the measured time of each part, and the idle minutes until it
 * pauses are a part of their own. Atlas and Spanner are paid from their creation to their deletion, while all the other
 * targets run too: they stay one sum.
 *
 * <p>Checked against the counters of AWS (CloudWatch) for the run of 2026-12-07, 05:06 UTC. DynamoDB: 124,200 write and
 * 38,950 read units, the same as here to the unit. Aurora: 0.62 (PostgreSQL) and 0.64 (MySQL) ACU-hours, about the upper
 * end of the range. For the run of 2026-12-28, 13:34 UTC. DynamoDB: 125,336 write units, the same as here; 64,570 read units
 * against 42,214 here, which does not see the orders that a poller reads in vain. Aurora: 0.71 and 0.86 ACU-hours against at
 * most 0.62 and 0.68 here, which does not see the minutes between the creation of a cluster and its first use.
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
    /** A query returns ten orders (5 to 8 KB), eventually consistent: 2 × 4 KB / 2. */
    static final double DDB_RRU_PER_QUERY = 1;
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

    /** A part of a run that has a price of its own. */
    enum Part {
        FILL("fill", "filling the table"),
        MATRIX("matrix", "the matrix of operations (with its warm-up)"),
        UPDATE_RACE("update-race", "the race of the updates"),
        POLLER_RACE("poller-race", "the race of the pollers"),
        CLEANUP("cleanup", "deleting what is left"),
        WAITING("waiting", "waking up, and idle until it pauses"),
        WHOLE_RUN("whole-run", "the whole run, not split");

        /** The name in {@code results.json}. */
        final String id;
        final String title;

        Part(String id, String title) {
            this.id = id;
            this.title = title;
        }
    }

    /**
     * One line of the bill: {@code units} of what is billed, at {@code price} dollars per {@code per} units.
     *
     * @param unitsFrom the lower end where the estimate is a range, else the same as {@code units}
     */
    record Item(Part part, String billed, double unitsFrom, double units, double price, double per) {

        double usdFrom() {
            return unitsFrom * price / per;
        }

        double usd() {
            return units * price / per;
        }
    }

    /**
     * What one part of a run asked of its target.
     *
     * @param update     updates that were stored
     * @param refused    updates that were refused because the version was another one
     * @param search     searches that go to an index
     * @param newestRows orders in the table × queries for the newest order of every user
     * @param polled     orders that the pollers took, {@code lost} their attempts that came too late, {@code looks} their
     *                   requests that only looked for candidates
     */
    private record Work(long ping, long create, long load, long update, long refused, long delete, long search,
                        long newest, long newestRows, long polled, long lost, long looks) {

        static Work creates(long n) {
            return new Work(0, n, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
        }

        static Work deletes(long n) {
            return new Work(0, 0, 0, 0, 0, n, 0, 0, 0, 0, 0, 0);
        }
    }

    private BenchCost() {
    }

    /** The parts of a run, by the requests that each of them made. */
    private static Map<Part, Work> work(BenchReport.Result r) {
        Map<Part, Work> work = new EnumMap<>(Part.class);
        long filled = r.fills().stream().mapToLong(OpStats::count).sum();
        work.put(Part.FILL, Work.creates(filled));
        List<BenchReport.Cell> cells = new ArrayList<>(r.cells());
        if (r.warmUp() != null) {
            cells.add(r.warmUp());
        }
        long newest = count(cells, CrudBenchmarkTest.NEWEST);
        work.put(Part.MATRIX, new Work(count(cells, CrudBenchmarkTest.PING), count(cells, "create"), count(cells, "load by id"),
                count(cells, "update (version check)"), 0, count(cells, "delete"),
                cells.stream().flatMap(c -> c.ops().stream()).filter(s -> s.op.startsWith("search:"))
                        .mapToLong(OpStats::count).sum() - newest,
                newest, cells.stream().mapToLong(c -> count(List.of(c), CrudBenchmarkTest.NEWEST) * c.tableSize()).sum(), 0, 0, 0));
        BenchReport.Race race = r.race();
        if (race != null) {
            long won = race.winners().stream().mapToLong(Integer::longValue).sum();
            work.put(Part.UPDATE_RACE, new Work(0, race.rounds(), race.rounds(), won, (long) race.rounds() * race.threads() - won,
                    race.rounds(), 0, 0, 0, 0, 0, 0));
        }
        long polled = r.polls().stream().mapToLong(PollerRace.Result::taken).sum();
        if (!r.polls().isEmpty()) {
            work.put(Part.POLLER_RACE, new Work(0, 0, 0, 0, 0, 0, 0, 0, 0, polled,
                    r.polls().stream().mapToLong(PollerRace.Result::lost).sum(),
                    r.polls().stream().mapToLong(PollerRace.Result::looks).sum()));
        }
        // the pollers empty the table; what they did not take is deleted one by one
        if (filled > polled) {
            work.put(Part.CLEANUP, Work.deletes(filled - polled));
        }
        return work;
    }

    private static long count(List<BenchReport.Cell> cells, String op) {
        return cells.stream().flatMap(c -> c.ops().stream()).filter(s -> s.op.equals(op)).mapToLong(OpStats::count).sum();
    }

    /** Every line of the bill of one target; empty for a target without prices (local). */
    static List<Item> items(BenchReport.Result r) {
        List<Item> items = switch (r.name()) {
            case "aurora-postgres", "aurora-mysql" -> aurora(r);
            case "dynamodb" -> dynamoDb(r);
            case "s3" -> s3(r);
            case "s3-express" -> s3Express(r);
            case "mongodb-atlas" -> atlas(r);
            case "firestore" -> firestore(r);
            case "spanner" -> spanner(r);
            default -> List.of();
        };
        return items.stream().filter(i -> i.units() > 0).toList();
    }

    /** The estimate for one target (the upper end of a range), or empty for a target without prices (local). */
    static OptionalDouble estimate(BenchReport.Result r) {
        List<Item> items = items(r);
        return items.isEmpty() ? OptionalDouble.empty() : OptionalDouble.of(items.stream().mapToDouble(Item::usd).sum());
    }

    /** What is paid, in words: for the report. */
    private static String how(String target) {
        return switch (target) {
            case "aurora-postgres", "aurora-mysql" -> String.format(Locale.ROOT, "its capacity by the second, 0.5–2 ACU, split by the "
                            + "measured time; the wait is %d idle minutes until it pauses; I/O ($%.2f per million) adds a few cents at most",
                    (int) (AURORA_IDLE_AFTER_RUN_S / 60), AURORA_IO_PER_MILLION);
            case "dynamodb" -> String.format(Locale.ROOT, "requests: %d write units for a write (table + 2 indexes), 1 for a refused one; "
                    + "twice as much if an order is over 1 KB", DDB_WRU_PER_WRITE);
            case "s3", "s3-express" -> "requests: a refused PUT counts like any other, a LIST costs as much as a PUT, DELETEs are free";
            case "mongodb-atlas" -> "an M10 (3 nodes, 2 vCPU, 2 GB) for the whole job, by the hour: asked for at its start, deleted at its end";
            case "firestore" -> String.format(Locale.ROOT, "requests: %d write units for a create or a delete, %d for an update; the price page "
                            + "names no charge for a transaction. A range, because the newest order per user reads the whole table",
                    FIRESTORE_WU_PER_WRITE, FIRESTORE_WU_PER_UPDATE);
            case "spanner" -> "100 processing units from just before the tests to their end, one hour at least";
            default -> "(no estimate)";
        };
    }

    private static final Set<Part> SPLIT = EnumSet.of(Part.FILL, Part.MATRIX, Part.UPDATE_RACE, Part.POLLER_RACE, Part.CLEANUP);

    /** The Markdown section; empty when no cloud target ran. */
    static String markdown(List<BenchReport.Result> results) {
        List<BenchReport.Result> cloud = results.stream().filter(r -> r.kind() == BenchTarget.Kind.CLOUD).toList();
        if (cloud.isEmpty()) {
            return "";
        }
        StringBuilder md = new StringBuilder();
        md.append("### What this run cost in the clouds (estimate)\n\n");
        md.append("Worked out from the requests and the time of this run, at ").append(PRICES_OF)
          .append(". Not read from a bill; free tiers are not subtracted. The local targets cost nothing. US dollars; ")
          .append("where there is a range, its upper end.\n\n");
        md.append("| target | filling the table | the matrix | race of the updates | race of the pollers | the clean-up | the rest | total, $ | what is paid |\n");
        md.append("|---|--:|--:|--:|--:|--:|--:|--:|---|\n");
        Map<Part, Double> sums = new EnumMap<>(Part.class);
        double total = 0;
        for (BenchReport.Result r : cloud) {
            List<Item> items = items(r);
            md.append("| ").append(r.name()).append(" |");
            for (Part part : SPLIT) {
                double usd = usd(items, EnumSet.of(part));
                sums.merge(part, usd, Double::sum);
                md.append(usd == 0 ? " — |" : String.format(Locale.ROOT, " %.4f |", usd));
            }
            double rest = usd(items, EnumSet.complementOf(EnumSet.copyOf(SPLIT)));
            double from = items.stream().mapToDouble(Item::usdFrom).sum();
            double all = usd(items, EnumSet.allOf(Part.class));
            total += all;
            md.append(rest == 0 ? " — |" : String.format(Locale.ROOT, " %.4f |", rest))
              .append(String.format(Locale.ROOT, from < all ? " **%2$.3f** (from %1$.3f) |" : " **%2$.3f** |", from, all))
              .append(" ").append(how(r.name())).append(" |\n");
        }
        md.append("| **all** |");
        SPLIT.forEach(part -> md.append(String.format(Locale.ROOT, " %.4f |", sums.get(part))));
        md.append(String.format(Locale.ROOT, " %.4f | **%.2f** | |%n%n",
                Math.max(0, total - sums.values().stream().mapToDouble(Double::doubleValue).sum()), total));
        md.append("*The rest*: for Aurora the time it wakes up and the idle minutes until it pauses; for MongoDB Atlas and Spanner everything: ")
          .append("they are paid while they exist, also when the other targets have their turn, so a price for each race would be made up; ")
          .append("so their clean-up is in it too. The matrix includes the warm-up. *The clean-up*: deleting what the pollers left. Not counted: the minutes between the creation of an Aurora cluster and ")
          .append("its first use (at most 15, then it pauses), $0.02–0.06 for each cluster that this run had to create.\n\n");
        md.append("<details><summary>Every line of the estimate</summary>\n\n");
        md.append("| target | part of the run | billed | units | price, $ | this run, $ |\n|---|---|---|--:|--:|--:|\n");
        for (BenchReport.Result r : cloud) {
            for (Item i : items(r)) {
                boolean range = i.unitsFrom() < i.units();
                md.append(String.format(Locale.ROOT, "| %s | %s | %s | %s%s | %s | %s%.5f |%n", r.name(), i.part().title, i.billed(),
                        range ? units(i.unitsFrom()) + "–" : "", units(i.units()), price(i),
                        range ? String.format(Locale.ROOT, "%.5f–", i.usdFrom()) : "", i.usd()));
            }
        }
        md.append("\n</details>\n\n");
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

    private static double usd(List<Item> items, Set<Part> parts) {
        return items.stream().filter(i -> parts.contains(i.part())).mapToDouble(Item::usd).sum();
    }

    private static String units(double units) {
        return units == Math.rint(units) ? String.format(Locale.ROOT, "%,.0f", units) : String.format(Locale.ROOT, "%,.4f", units);
    }

    private static String price(Item i) {
        String price = BigDecimal.valueOf(i.price()).stripTrailingZeros().toPlainString();
        return i.per() == 1 ? price : price + String.format(Locale.ROOT, " per %,.0f", i.per());
    }

    /** By the measured time of each part, between 0.5 and 2 ACU: which of them it was, the run cannot see. */
    private static List<Item> aurora(BenchReport.Result r) {
        List<Item> items = new ArrayList<>();
        r.seconds().forEach((part, seconds) -> items.add(acuHours(part, seconds)));
        items.add(acuHours(Part.WAITING, AURORA_IDLE_AFTER_RUN_S
                + Optional.ofNullable(r.firstConnect()).map(d -> d.toMillis() / 1000.0).orElse(0.0)));
        return items;
    }

    private static Item acuHours(Part part, double seconds) {
        return new Item(part, "ACU-hours", 0.5 * seconds / 3600, 2 * seconds / 3600, AURORA_ACU_HOUR, 1);
    }

    private static List<Item> dynamoDb(BenchReport.Result r) {
        List<Item> items = new ArrayList<>();
        work(r).forEach((part, w) -> {
            // refused, or too late: nothing is written, but the request is billed for the table
            long write = (w.create + w.update + w.delete + w.polled) * DDB_WRU_PER_WRITE + w.refused + w.lost;
            double read = w.ping                          // strongly consistent: 1 unit even for a missing key
                    + w.load * 0.5                        // eventually consistent, up to 4 KB
                    + (w.search + w.newest) * DDB_RRU_PER_QUERY
                    + w.polled * DDB_RRU_PER_SCANNED + w.looks;
            items.add(exactly(part, "write units", write, DDB_WRITE_PER_MILLION, 1e6));
            items.add(exactly(part, "read units", read, DDB_READ_PER_MILLION, 1e6));
        });
        return items;
    }

    private static List<Item> s3(BenchReport.Result r) {
        return s3(r, S3_PUT_PER_THOUSAND, S3_GET_PER_THOUSAND, 0);
    }

    private static List<Item> s3Express(BenchReport.Result r) {
        return s3(r, S3X_PUT_PER_THOUSAND, S3X_GET_PER_THOUSAND, S3X_UPLOAD_PER_GB);
    }

    private static List<Item> s3(BenchReport.Result r, double putPrice, double getPrice, double uploadPerGb) {
        List<Item> items = new ArrayList<>();
        work(r).forEach((part, w) -> {
            long puts = w.create + w.update + w.refused;
            items.add(exactly(part, "PUT", puts, putPrice, 1000));
            items.add(exactly(part, "LIST", w.looks, putPrice, 1000));
            items.add(exactly(part, "GET and HEAD", w.ping + w.load + w.polled + w.lost, getPrice, 1000));
            if (uploadPerGb > 0) {
                items.add(exactly(part, "GB uploaded", puts * ORDER_KB / 1024 / 1024, uploadPerGb, 1));
            }
        });
        return items;
    }

    /**
     * The cluster lives as long as the job: asked for before the build, ready about 10 minutes later
     * (when the tests start), deleted after every target. So: those minutes plus the whole test run
     * up to now (the uptime of this JVM), not only the seconds of the Atlas target itself. Atlas bills
     * by the hour: a range from the minutes to the full hours.
     */
    private static List<Item> atlas(BenchReport.Result r) {
        double hours = (ATLAS_START_S + testSeconds(r)) / 3600;
        return List.of(new Item(Part.WHOLE_RUN, "hours of an M10", hours, Math.max(1, Math.ceil(hours)), ATLAS_M10_HOUR, 1));
    }

    /**
     * Every operation is billed: writes and deletes by the order and its index entries, reads by the
     * data read. A range, because of the newest order per user, which reads the whole table: by
     * a scan (many orders to a read unit) or through an index (at least one read unit for each).
     *
     * <p>An update is a transaction of a statement and a commit. Google's price page (read on 2026-12-28) counts what is read and
     * written and names no charge for a transaction, so it costs what the single statement did; a refused one only reads.
     * Not counted: what was sent again after the error 112, one read unit each.
     */
    private static List<Item> firestore(BenchReport.Result r) {
        List<Item> items = new ArrayList<>();
        work(r).forEach((part, w) -> {
            long write = (w.create + w.delete + w.polled) * FIRESTORE_WU_PER_WRITE + w.update * FIRESTORE_WU_PER_UPDATE;
            long read = w.load + w.update + w.refused + w.delete + w.polled + w.lost + w.search * FIRESTORE_RU_PER_SEARCH;
            items.add(exactly(part, "write units", write, FIRESTORE_WRITE_PER_MILLION, 1e6));
            items.add(new Item(part, "read units", read + w.newestRows * FIRESTORE_ORDER_KB / 4, read + w.newestRows,
                    FIRESTORE_READ_PER_MILLION, 1e6));
        });
        return items;
    }

    /** The instance lives as long as the tests of every target, not only its own. */
    private static List<Item> spanner(BenchReport.Result r) {
        return List.of(exactly(Part.WHOLE_RUN, "hours of 100 processing units",
                Math.max(1, (testSeconds(r) + SPANNER_AROUND_S) / 3600), SPANNER_100_PU_HOUR, 1));
    }

    private static Item exactly(Part part, String billed, double units, double price, double per) {
        return new Item(part, billed, units, units, price, per);
    }

    /** The tests of every target so far. */
    private static double testSeconds(BenchReport.Result r) {
        return Math.max(r.seconds().values().stream().mapToDouble(Double::doubleValue).sum(),
                ManagementFactory.getRuntimeMXBean().getUptime() / 1000.0);
    }
}
