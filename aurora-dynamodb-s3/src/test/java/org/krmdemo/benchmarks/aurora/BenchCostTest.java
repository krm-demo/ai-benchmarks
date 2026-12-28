package org.krmdemo.benchmarks.aurora;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The estimates of the targets that only a paid run reaches, on a full run made of numbers alone. */
class BenchCostTest {

    private static final List<Integer> THREADS = List.of(1, 4, 16, 64, 100);
    private static final int TABLE = 10_000;

    @Test
    void firestoreCostsWhatItsOperationsRead() {
        BenchReport.Result run = run("firestore");
        assertEquals(0.15, BenchCost.estimate(run).orElseThrow(), 0.01);
        String md = BenchCost.markdown(List.of(run));
        assertTrue(md.contains("| firestore | 150,560 write units (5 for a create or a delete, 3 for an update)"), md);
        assertTrue(md.contains("| 0.069–0.150 |"), md);
    }

    @Test
    void spannerIsPaidForAnHourAtLeast() {
        BenchReport.Result run = run("spanner");
        assertEquals(0.09, BenchCost.estimate(run).orElseThrow(), 0.001);
        assertTrue(BenchCost.markdown(List.of(run)).contains("for 60 min (one hour at least)"));
    }

    @Test
    void theWholeReportOfBoth() {
        BenchReport report = new BenchReport();
        report.put(run("firestore"));
        report.put(run("spanner"));
        String md = report.markdown();
        assertTrue(md.contains("cloud: firestore") && md.contains("cloud: spanner"), md);
        assertTrue(BenchResults.json(List.of(run("firestore"), run("spanner"))).contains("\"estimatedCostUsd\""));
    }

    /** The race of the pollers over 10 000 orders: cents, where every request is billed. */
    @Test
    void whatThePollersAdd() {
        for (Map.Entry<String, Double> e : Map.of("dynamodb", 0.020, "s3", 0.021, "s3-express", 0.004, "firestore", 0.001).entrySet()) {
            double without = BenchCost.estimate(run(e.getKey())).orElseThrow();
            // 256 pollers, each through the ten pages of its own share and a few more; 500 attempts lost
            PollerRace.Result race = new PollerRace.Result("numbers alone", 256, 10, TABLE, TABLE, 50, 3, TABLE - 53, 5,
                    0, 0, false, 0, stats("poll", TABLE - 53), 3_300, 500);
            double with = BenchCost.estimate(run(e.getKey(), race)).orElseThrow();
            assertEquals(e.getValue(), with - without, 0.001, e.getKey());
        }
    }

    private static BenchReport.Result run(String name, PollerRace.Result... polls) {
        return run(name, List.of(polls));
    }

    private static BenchReport.Result run(String name, List<PollerRace.Result> polls) {
        List<BenchReport.Cell> cells = THREADS.stream().map(k -> {
            int n = CrudBenchmarkTest.ops(k);
            List<OpStats> ops = new java.util.ArrayList<>(List.of(stats(CrudBenchmarkTest.PING, n), stats("create", n),
                    stats("load by id", n), stats("update (version check)", n)));
            for (String search : CrudBenchmarkTest.SEARCHES) {
                ops.add(stats(search, n));
            }
            ops.add(stats(CrudBenchmarkTest.NEWEST, k * Math.max(1, (10 + k - 1) / k)));
            ops.add(stats("delete", n));
            return new BenchReport.Cell(TABLE, k, List.copyOf(ops));
        }).toList();
        return new BenchReport.Result(BenchTarget.Kind.CLOUD, name, "numbers alone", null, 0, THREADS,
                List.of(stats("create", TABLE)), cells,
                new BenchReport.Race(20, 16, java.util.Collections.nCopies(20, 1), Map.of("IllegalStateException", 300), true),
                polls);
    }

    private static OpStats stats(String op, int count) {
        OpStats s = new OpStats(op);
        long t0 = System.nanoTime();
        for (int i = 0; i < count; i++) {
            s.since(t0);
        }
        return OpStats.merge(op, List.of(s), 1_000_000);
    }
}
