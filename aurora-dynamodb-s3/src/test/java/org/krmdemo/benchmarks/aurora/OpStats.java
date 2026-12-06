package org.krmdemo.benchmarks.aurora;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * The latencies of one kind of operation: how many, how long in total, percentiles. One thread
 * writes one instance; the threads of a parallel step each have their own, and {@link #merge}
 * puts them together with the wall-clock time of the whole step.
 */
final class OpStats {

    final String op;
    private long[] nanos = new long[1024];
    private int count;
    /** The wall-clock time of a parallel step; 0 for a sequential one (then the sum is the wall time). */
    private long wallNanos;

    OpStats(String op) {
        this.op = op;
    }

    /** Records one operation that started at {@code startNanos} ({@link System#nanoTime()}). */
    void since(long startNanos) {
        if (count == nanos.length) {
            nanos = Arrays.copyOf(nanos, count * 2);
        }
        nanos[count++] = System.nanoTime() - startNanos;
    }

    /** The operations of several threads that ran in parallel for {@code wallNanos}. */
    static OpStats merge(String op, List<OpStats> parts, long wallNanos) {
        OpStats all = new OpStats(op);
        int n = parts.stream().mapToInt(p -> p.count).sum();
        all.nanos = new long[Math.max(1, n)];
        for (OpStats p : parts) {
            System.arraycopy(p.nanos, 0, all.nanos, all.count, p.count);
            all.count += p.count;
        }
        all.wallNanos = wallNanos;
        return all;
    }

    int count() {
        return count;
    }

    /** The time the operations took added up (in parallel, more than the time on the clock). */
    double totalSeconds() {
        long sum = 0;
        for (int i = 0; i < count; i++) sum += nanos[i];
        return sum / 1e9;
    }

    /** The time on the clock: the wall time of a parallel step, the sum of a sequential one. */
    double wallSeconds() {
        return wallNanos > 0 ? wallNanos / 1e9 : totalSeconds();
    }

    /** Operations per second on the clock. */
    double opsPerSecond() {
        double t = wallSeconds();
        return t == 0 ? 0 : count / t;
    }

    /** The percentile in milliseconds, for example {@code p(95)}. */
    double p(double percent) {
        if (count == 0) return 0;
        long[] sorted = Arrays.copyOf(nanos, count);
        Arrays.sort(sorted);
        int i = (int) Math.ceil(percent / 100.0 * count) - 1;
        return sorted[Math.max(0, Math.min(i, count - 1))] / 1e6;
    }

    /** One row of the Markdown table of {@link BenchReport}. */
    String markdownRow() {
        return String.format(Locale.ROOT, "| %s | %,d | %.2f | %,.0f | %.3f | %.3f | %.3f | %.3f |",
                op, count, wallSeconds(), opsPerSecond(), p(50), p(95), p(99), p(100));
    }

    static final String MARKDOWN_HEADER = """
            | operation | count | time, s | ops/s | p50, ms | p95, ms | p99, ms | max, ms |
            |---|--:|--:|--:|--:|--:|--:|--:|""";
}
