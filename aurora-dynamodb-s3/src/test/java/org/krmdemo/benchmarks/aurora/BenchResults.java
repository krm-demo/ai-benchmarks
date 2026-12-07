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

    /** Bump when a field changes its meaning or goes away; adding fields keeps the version. */
    static final int FORMAT = 1;

    record Run(int format, String benchmark, String title, String writtenAt, String region,
               Optional<GitHubRun> github, int latencyOrders, int loadOrders, int ordersPerUser,
               int raceRounds, int raceThreads, String pricesOf, double estimatedCostUsd,
               List<Target> targets) {}

    /** Where the run happened, when it ran in GitHub Actions. */
    record GitHubRun(String repository, String runId, String url, String sha, String ref) {}

    record Target(String name, String kind, String about, Double firstConnectSeconds, int removedLeftovers,
                  int threads, List<Op> sequential, List<Op> parallel, Race race, Double estimatedCostUsd) {}

    record Op(String op, int count, double timeSeconds, double opsPerSecond,
              double p50, double p95, double p99, double max) {}

    record Race(int rounds, int threads, List<Integer> winners, Map<String, Integer> refusals,
                boolean versionsOk, boolean ok) {}

    private BenchResults() {
    }

    static String json(List<BenchReport.Result> results, int latencyOrders, int loadOrders, int ordersPerUser) {
        List<Target> targets = results.stream().map(BenchResults::target).toList();
        double cost = targets.stream().map(Target::estimatedCostUsd).filter(c -> c != null)
                .mapToDouble(Double::doubleValue).sum();
        Run run = new Run(FORMAT, "aurora-dynamodb-s3", "Что тебе снится, крейсер Аврора?",
                Instant.now().truncatedTo(ChronoUnit.SECONDS).toString(),
                Optional.ofNullable(System.getenv("AWS_REGION")).orElse(null),
                github(), latencyOrders, loadOrders, ordersPerUser,
                CrudBenchmarkTest.RACE_ROUNDS, CrudBenchmarkTest.RACE_THREADS, BenchCost.PRICES_OF,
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
        return new Target(r.name(), r.kind().name().toLowerCase(), r.about(),
                r.firstConnect() == null ? null : round(r.firstConnect().toMillis() / 1000.0, 1),
                r.removedLeftovers(), r.threads(),
                r.sequential().stream().map(BenchResults::op).toList(),
                r.parallel().stream().map(BenchResults::op).toList(),
                race == null ? null : new Race(race.rounds(), race.threads(), race.winners(), race.refusals(),
                        race.versionsOk(), race.ok()),
                r.kind() == BenchTarget.Kind.CLOUD && BenchCost.estimate(r).isPresent()
                        ? round(BenchCost.estimate(r).getAsDouble(), 4) : null);
    }

    private static Op op(OpStats s) {
        return new Op(s.op, s.count(), round(s.wallSeconds(), 3), round(s.opsPerSecond(), 1),
                round(s.p(50), 3), round(s.p(95), 3), round(s.p(99), 3), round(s.p(100), 3));
    }

    private static double round(double v, int digits) {
        double f = Math.pow(10, digits);
        return Math.round(v * f) / f;
    }
}
