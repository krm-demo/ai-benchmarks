package org.krmdemo.benchmarks.aurora;

import org.junit.jupiter.api.Test;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
        assertTrue(md.contains("| firestore | 0.0130 | 0.1228 | 0.0001 | — | 0.0135 | — | **0.149** (from 0.069) |"), md);
        assertTrue(md.contains("| firestore | filling the table | write units | 50,000 | 0.26 per 1,000,000 | 0.01300 |"), md);
    }

    @Test
    void spannerIsPaidForAnHourAtLeast() {
        BenchReport.Result run = run("spanner");
        assertEquals(0.09, BenchCost.estimate(run).orElseThrow(), 0.001);
        String md = BenchCost.markdown(List.of(run));
        assertTrue(md.contains("| spanner | — | — | — | — | — | 0.0900 | **0.090** |"), md);
    }

    /** Aurora bills its capacity by the second: each part of the run by its own time, and the wait after it. */
    @Test
    void auroraIsSplitByTheTimeOfEachPart() {
        BenchReport.Result run = run("aurora-postgres");
        Map<BenchCost.Part, Double> usd = new EnumMap<>(BenchCost.Part.class);
        BenchCost.items(run).forEach(i -> usd.merge(i.part(), i.usd(), Double::sum));
        assertEquals(0.020, usd.get(BenchCost.Part.MATRIX), 1e-9);          // 2 ACU × 300 s
        assertEquals(0.002, usd.get(BenchCost.Part.POLLER_RACE), 1e-9);     // 2 ACU × 30 s
        assertEquals(0.060, usd.get(BenchCost.Part.WAITING), 1e-9);         // 2 ACU × 15 min
        assertEquals(usd.values().stream().mapToDouble(d -> d).sum(), BenchCost.estimate(run).orElseThrow(), 1e-9);
    }

    @Test
    void theWholeReportOfBoth() {
        BenchReport report = new BenchReport();
        report.put(run("firestore"));
        report.put(run("spanner"));
        String md = report.markdown();
        assertTrue(md.contains("cloud: firestore") && md.contains("cloud: spanner"), md);
        String json = BenchResults.json(List.of(run("firestore"), run("spanner")));
        assertTrue(json.contains("\"estimatedCostUsd\"") && json.contains("\"update-race\"") && json.contains("\"whole-run\""), json);
    }

    /** Every target has an estimate; the log shows the section as it looks on the page of a run. */
    @Test
    void everyTargetHasAnEstimate() {
        List<BenchReport.Result> all = Stream.of("aurora-postgres", "aurora-mysql", "dynamodb", "s3", "s3-express",
                "mongodb-atlas", "firestore", "spanner").map(BenchCostTest::run).toList();
        all.forEach(r -> assertTrue(BenchCost.estimate(r).orElse(0) > 0, r.name()));
        String md = BenchCost.markdown(all);
        assertFalse(md.contains("(no estimate)"), md);
        System.out.println(md);
    }

    /** The race of the pollers over 10 000 orders: cents, where every request is billed. */
    @Test
    void whatTheRaceOfThePollersCosts() {
        for (Map.Entry<String, Double> e : Map.of("dynamodb", 0.0198, "s3", 0.0207, "s3-express", 0.0040, "firestore", 0.0135).entrySet()) {
            // 256 pollers, each through the ten pages of its own share and a few more; 500 attempts lost
            PollerRace.Result race = new PollerRace.Result("numbers alone", 256, 10, TABLE, TABLE, 50, 3, TABLE - 53, 5,
                    0, 0, false, 0, stats("poll", TABLE - 53), 3_300, 500);
            List<BenchCost.Item> items = BenchCost.items(run(e.getKey(), race));
            assertEquals(e.getValue(), items.stream().filter(i -> i.part() == BenchCost.Part.POLLER_RACE)
                    .mapToDouble(BenchCost.Item::usd).sum(), 0.0001, e.getKey());
            assertTrue(items.stream().noneMatch(i -> i.part() == BenchCost.Part.CLEANUP), "the pollers leave nothing to delete");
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
                polls, null, new EnumMap<>(Map.of(BenchCost.Part.FILL, 10.0, BenchCost.Part.MATRIX, 300.0,
                        BenchCost.Part.UPDATE_RACE, 20.0, BenchCost.Part.POLLER_RACE, 30.0)));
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
