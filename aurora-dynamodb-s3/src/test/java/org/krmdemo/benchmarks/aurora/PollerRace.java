package org.krmdemo.benchmarks.aurora;

import org.krmdemo.benchmarks.aurora.model.Order;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.LongAdder;

/**
 * The race of the pollers: a table full of orders, all of them ready, and a pool of pollers that empty it
 * as fast as the storage lets them. The same for every storage; what differs is its {@link OrderPoller}.
 *
 * <ol>
 *   <li><b>One poller alone</b> takes a tenth of the table, for {@link #ALONE} at most: what one connection
 *       can do, and the measure for the next step.</li>
 *   <li><b>All together</b> take the rest. Every poller has its connection before the start, all start at
 *       the same moment, and each asks for the next orders until every order of the table has been taken.</li>
 * </ol>
 *
 * It proves as well as it measures: every order is taken exactly once and none is lost ({@link Result#ok()}).
 */
final class PollerRace {

    /** Orders that a poller asks for at once, where the storage can give several: what SQS allows in one receive. */
    static final int BATCH = Integer.getInteger("bench.poll.batch", 10);
    static final Duration ALONE = Duration.ofSeconds(3);
    /** Polls of the poller alone that are not counted: the first ones load classes and open connections. */
    private static final int WARM_UP_POLLS = 3;
    /** A race that takes longer is stopped, and its speed is that of the orders taken so far. */
    static final Duration LIMIT = Duration.ofSeconds(Integer.getInteger("bench.poll.limit", 120));
    /** Orders are missing and nobody has got any for so long: they are lost. */
    private static final Duration SILENCE = Duration.ofSeconds(15);

    /**
     * What one race measured.
     *
     * @param table        orders in the table before the race
     * @param taken        different orders taken in the whole race, the warm-up included
     * @param aloneOrders  taken by the poller alone, in {@code aloneSeconds}
     * @param orders       different orders taken by all together, in {@code seconds}: from the start to the last order
     * @param twice        orders that were handed out more than once
     * @param missing      orders of the table that nobody has got, although the storage had nothing more to give
     * @param stopped      the race met {@link #LIMIT} before the table was empty
     * @param strangers    orders that were not of this run (left by a broken one)
     * @param polls        the polls of all together that brought something, with their latency
     * @param looks        requests that only looked for candidates
     * @param lost         attempts to take an order that another poller was faster at
     */
    record Result(String how, int pollers, int batch, int table, int taken, int aloneOrders, double aloneSeconds,
                  int orders, double seconds, int twice, int missing, boolean stopped, int strangers,
                  OpStats polls, long looks, long lost) {

        /** Every order exactly once. A race that was stopped is slow, not wrong. */
        boolean ok() {
            return twice == 0 && missing == 0;
        }

        double alonePerSecond() {
            return aloneSeconds == 0 ? 0 : aloneOrders / aloneSeconds;
        }

        double perSecond() {
            return seconds == 0 ? 0 : orders / seconds;
        }

        double perPoll() {
            return polls.count() == 0 ? 0 : (double) orders / polls.count();
        }
    }

    /** Who has got what: the judge of the race. */
    static final class Ledger {
        private final Set<UUID> open = ConcurrentHashMap.newKeySet();
        private final Set<UUID> taken = ConcurrentHashMap.newKeySet();
        private final Set<UUID> alive;
        private final LongAdder twice = new LongAdder();
        private final LongAdder strangers = new LongAdder();
        private volatile long last = System.nanoTime();

        Ledger(Set<UUID> table, Set<UUID> alive) {
            this.open.addAll(table);
            this.alive = alive;
        }

        int twice() {
            return twice.intValue();
        }

        /** Returns how many of them were new. */
        int take(List<Order> orders) {
            int fresh = 0;
            for (Order order : orders) {
                UUID id = order.orderId();
                if (open.remove(id)) {
                    taken.add(id);
                    alive.remove(id);
                    last = System.nanoTime();
                    fresh++;
                } else if (taken.contains(id)) {
                    twice.increment();
                } else {
                    strangers.increment();
                }
            }
            return fresh;
        }
    }

    private PollerRace() {
    }

    /**
     * Empties the table.
     *
     * @param table the orders in it
     * @param alive the orders that somebody has to delete at the end of the run: those taken here leave it
     */
    static Result run(OrderPoller poller, int pollers, Set<UUID> table, Set<UUID> alive) throws Exception {
        return run(poller, pollers, table, alive, SILENCE);
    }

    static Result run(OrderPoller poller, int pollers, Set<UUID> table, Set<UUID> alive, Duration silence)
            throws Exception {
        Ledger ledger = new Ledger(table, alive);
        OrderPoller.Tally alone = new OrderPoller.Tally();
        int aloneOrders = 0;
        long aloneNanos = 0;
        try (OrderPoller.Session one = poller.open(0, 1)) {
            for (int i = 0; i < WARM_UP_POLLS; i++) {
                ledger.take(one.poll(BATCH, alone));
            }
            while (aloneOrders < table.size() / 10 && aloneNanos < ALONE.toNanos()) {
                long t0 = System.nanoTime();
                List<Order> orders = one.poll(BATCH, alone);
                aloneNanos += System.nanoTime() - t0;
                if (orders.isEmpty()) {
                    break;
                }
                aloneOrders += ledger.take(orders);
            }
        }

        int before = ledger.taken.size();
        List<OpStats> polls = new ArrayList<>();
        List<OrderPoller.Tally> tallies = new ArrayList<>();
        CountDownLatch ready = new CountDownLatch(pollers);
        CountDownLatch go = new CountDownLatch(1);
        long[] start = new long[1];
        try (ExecutorService pool = Executors.newFixedThreadPool(pollers)) {
            List<Future<Void>> running = new ArrayList<>();
            for (int k = 0; k < pollers; k++) {
                int me = k;
                OpStats mine = new OpStats("poll");
                OrderPoller.Tally tally = new OrderPoller.Tally();
                polls.add(mine);
                tallies.add(tally);
                running.add(pool.submit(() -> {
                    try (OrderPoller.Session session = openAndReport(poller, me, pollers, ready)) {
                        go.await();
                        while (!ledger.open.isEmpty()) {
                            long t0 = System.nanoTime();
                            List<Order> orders = session.poll(BATCH, tally);
                            if (!orders.isEmpty()) {
                                mine.since(t0);
                                ledger.take(orders);
                            } else if (t0 - ledger.last > silence.toNanos()) {
                                return null;
                            } else {
                                Thread.sleep(1);     // the last orders are in the hands of the others
                            }
                            if (System.nanoTime() - start[0] > LIMIT.toNanos()) {
                                return null;
                            }
                        }
                        return null;
                    }
                }));
            }
            ready.await();
            start[0] = System.nanoTime();
            ledger.last = start[0];
            go.countDown();
            for (Future<Void> f : running) {
                try {
                    f.get();
                } catch (ExecutionException e) {
                    pool.shutdownNow();
                    throw e.getCause() instanceof Exception cause ? cause : e;
                }
            }
        }
        double seconds = (ledger.last - start[0]) / 1e9;
        int orders = ledger.taken.size() - before;
        boolean stopped = !ledger.open.isEmpty() && System.nanoTime() - start[0] > LIMIT.toNanos();
        if (!stopped) {
            // the storage must agree that nothing is left
            try (OrderPoller.Session last = poller.open(0, 1)) {
                List<Order> left;
                while (!(left = last.poll(BATCH, alone)).isEmpty()) {
                    ledger.take(left);
                }
            }
        }
        return new Result(poller.how(), pollers, BATCH, table.size(), ledger.taken.size(), aloneOrders, aloneNanos / 1e9, orders, seconds,
                ledger.twice(), stopped ? 0 : ledger.open.size(), stopped, ledger.strangers.intValue(),
                OpStats.merge("poll", polls, ledger.last - start[0]),
                alone.looks + tallies.stream().mapToLong(t -> t.looks).sum(),
                alone.lost + tallies.stream().mapToLong(t -> t.lost).sum());
    }

    /** A poller that cannot start still counts as ready: its error must end the race, not hang it. */
    private static OrderPoller.Session openAndReport(OrderPoller poller, int me, int all, CountDownLatch ready)
            throws Exception {
        try {
            return poller.open(me, all);
        } finally {
            ready.countDown();
        }
    }
}
