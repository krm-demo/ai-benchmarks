package org.krmdemo.benchmarks.aurora;

import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * {@code target/benchmark/results.json}: the numbers of {@link BenchReport} for machines (the
 * page of the benchmark on krm-demo.org, the archive of runs), next to {@code summary.md} for
 * people. Times in milliseconds, prices in US dollars.
 */
final class BenchResults {

    /** Bump when a field changes its meaning or goes away; adding fields keeps the version. 2: the matrix. */
    static final int FORMAT = 2;

    record Run(int format, String benchmark, String title, String writtenAt, String region,
               Optional<GitHubRun> github, List<Integer> tableSizes, List<Integer> threads, int opsMin,
               int opsPerThread, int ordersPerUser, int raceRounds, int raceThreads, int pollBatch, String pricesOf,
               double estimatedCostUsd, List<Target> targets) {}

    /** Where the run happened, when it ran in GitHub Actions. */
    record GitHubRun(String repository, String runId, String url, String sha, String ref) {}

    record Target(String name, String kind, String about, Double firstConnectSeconds, int removedLeftovers,
                  List<Integer> threads, List<Fill> fills, List<Cell> cells, Race race, List<Pollers> pollers,
                  Double estimatedCostUsd, List<Cost> costs) {}

    /**
     * One line of the estimate: {@code units} of what is billed, at {@code priceUsd} per {@code pricePer} of them.
     * {@code part}: fill, matrix, update-race, poller-race, cleanup, waiting (idle until it pauses) or whole-run (not
     * split). {@code …From}: the lower end of a range; {@code estimatedCostUsd} adds up the upper ends.
     */
    record Cost(String part, String billed, double unitsFrom, double units, double priceUsd, double pricePer,
                double usdFrom, double usd) {}

    /** Filling the table up to {@code tableSize} orders, with all threads of the target. */
    record Fill(int tableSize, int threads, Op create) {}

    record Cell(int tableSize, int threads, List<Op> ops) {}

    /** {@code speedup}: ops/s ÷ ops/s of the same operation and table at K = 1 (null where there is none). */
    record Op(String op, int count, double timeSeconds, double opsPerSecond, Double speedup,
              double p50, double p95, double p99, double max) {}

    record Race(int rounds, int threads, List<Integer> winners, Map<String, Integer> refusals,
                boolean versionsOk, boolean ok) {}

    /** One race of the pollers over the full table ({@link PollerRace.Result}). */
    record Pollers(String how, int pollers, int tableSize, double aloneOrdersPerSecond, int orders, double timeSeconds,
                   double ordersPerSecond, double ordersPerPoll, int polls, double p50, double p95, double p99,
                   long looks, long lost, int twice, int missing, boolean stopped, boolean ok) {}

    private BenchResults() {
    }

    static String json(List<BenchReport.Result> results) {
        List<Target> targets = results.stream().map(BenchResults::target).toList();
        double cost = targets.stream().map(Target::estimatedCostUsd).filter(c -> c != null)
                .mapToDouble(Double::doubleValue).sum();
        Run run = new Run(FORMAT, "aurora-dynamodb-s3", "Что тебе снится, крейсер Аврора?",
                Instant.now().truncatedTo(ChronoUnit.SECONDS).toString(),
                System.getenv("AWS_REGION"), github(), CrudBenchmarkTest.SIZES, CrudBenchmarkTest.LADDER,
                CrudBenchmarkTest.MIN_OPS, CrudBenchmarkTest.OPS_PER_THREAD, CrudBenchmarkTest.ORDERS_PER_USER,
                CrudBenchmarkTest.RACE_ROUNDS, CrudBenchmarkTest.RACE_THREADS, PollerRace.BATCH, BenchCost.PRICES_OF,
                round(cost, 4), targets);
        return JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT).build().writeValueAsString(run);
    }

    private static Optional<GitHubRun> github() {
        String repo = System.getenv("GITHUB_REPOSITORY");
        String id = System.getenv("GITHUB_RUN_ID");
        if (repo == null || id == null) {
            return Optional.empty();
        }
        String server = Optional.ofNullable(System.getenv("GITHUB_SERVER_URL")).orElse("https://github.com");
        return Optional.of(new GitHubRun(repo, id, server + "/" + repo + "/actions/runs/" + id,
                System.getenv("GITHUB_SHA"), System.getenv("GITHUB_REF_NAME")));
    }

    private static Target target(BenchReport.Result r) {
        BenchReport.Race race = r.race();
        List<Integer> sizes = r.sizes();
        int most = r.threads().get(r.threads().size() - 1);
        List<Fill> fills = new java.util.ArrayList<>();
        for (int i = 0; i < r.fills().size() && i < sizes.size(); i++) {
            fills.add(new Fill(sizes.get(i), most, op(r.fills().get(i), null)));
        }
        List<Cell> cells = r.cells().stream().map(c -> new Cell(c.tableSize(), c.threads(), c.ops().stream()
                .map(s -> op(s, r.cell(c.tableSize(), 1).flatMap(one -> one.op(s.op)).orElse(null)))
                .toList())).toList();
        return new Target(r.name(), r.kind().name().toLowerCase(), r.about(),
                r.firstConnect() == null ? null : round(r.firstConnect().toMillis() / 1000.0, 1),
                r.removedLeftovers(), r.threads(), fills, cells,
                race == null ? null : new Race(race.rounds(), race.threads(), race.winners(), race.refusals(),
                        race.versionsOk(), race.ok()),
                r.polls().stream().map(BenchResults::pollers).toList(),
                r.kind() == BenchTarget.Kind.CLOUD && BenchCost.estimate(r).isPresent()
                        ? round(BenchCost.estimate(r).getAsDouble(), 4) : null,
                BenchCost.items(r).stream().map(i -> new Cost(i.part().id, i.billed(), round(i.unitsFrom(), 6), round(i.units(), 6),
                        i.price(), i.per(), round(i.usdFrom(), 6), round(i.usd(), 6))).toList());
    }

    private static Pollers pollers(PollerRace.Result p) {
        return new Pollers(p.how(), p.pollers(), p.table(), round(p.alonePerSecond(), 1), p.orders(), round(p.seconds(), 3),
                round(p.perSecond(), 1), round(p.perPoll(), 2), p.polls().count(), round(p.polls().p(50), 3),
                round(p.polls().p(95), 3), round(p.polls().p(99), 3), p.looks(), p.lost(), p.twice(), p.missing(),
                p.stopped(), p.ok());
    }

    private static Op op(OpStats s, OpStats one) {
        Double speedup = one == null || one.opsPerSecond() == 0 ? null : round(s.opsPerSecond() / one.opsPerSecond(), 2);
        return new Op(s.op, s.count(), round(s.wallSeconds(), 3), round(s.opsPerSecond(), 1), speedup,
                round(s.p(50), 3), round(s.p(95), 3), round(s.p(99), 3), round(s.p(100), 3));
    }

    private static double round(double v, int digits) {
        double f = Math.pow(10, digits);
        return Math.round(v * f) / f;
    }
}
