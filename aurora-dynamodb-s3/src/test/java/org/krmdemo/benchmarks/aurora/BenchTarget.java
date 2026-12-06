package org.krmdemo.benchmarks.aurora;

import org.krmdemo.benchmarks.aurora.model.Order;
import org.krmdemo.benchmarks.aurora.model.OrderStatus;
import org.krmdemo.benchmarks.aurora.model.OrderType;

import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;

/**
 * One database under the CRUD benchmark ({@link CrudBenchmarkTest}): the same operations on
 * {@link Order}, whatever stores them.
 */
interface BenchTarget extends AutoCloseable {

    /** Where the database runs; the report keeps the two kinds apart. */
    enum Kind {
        /** In the JVM of the test (or on the same machine): for local games and unit tests. */
        LOCAL,
        /** A real managed database in AWS, reached over the network from the GitHub runner. */
        CLOUD
    }

    /** Short name for the report, for example {@code embedded-postgres}. */
    String name();

    Kind kind();

    /** One line about where it runs, for the report. */
    String about();

    /**
     * The cheapest request there is ({@code SELECT 1}, reading a key that does not exist): the
     * round trip to the database. The rest of the report minus this is the database itself.
     */
    void ping();

    /** A new order: {@code orderId} and {@code version} are null; returns the stored order. */
    Order create(Order order);

    Optional<Order> load(UUID orderId);

    /** Optimistic update: the order's {@code version} must be the stored one. */
    Order update(Order order);

    boolean delete(UUID orderId);

    /**
     * Whether the target can search at all ({@link #lookup}, {@link #byUser}, {@link #byDdaAccount}).
     * S3 cannot: it only stores and returns objects by key, so the benchmark skips the searches.
     */
    default boolean searches() {
        return true;
    }

    /** The user's most recently updated order of the type that is not cancelled. */
    Optional<Order> lookup(String userId, OrderType orderType);

    /** The user's orders, newest first; {@code status} null means any. */
    List<Order> byUser(String userId, OrderStatus status);

    /** The orders funded from a DDA account. */
    List<Order> byDdaAccount(String ddaAccNum);

    /**
     * The newest order of every user whose id starts with the prefix ({@code DISTINCT ON} in
     * Postgres); returns how many there are, or empty when the target cannot do it in one query.
     */
    default OptionalInt latestOrderPerUser(String userIdPrefix) {
        return OptionalInt.empty();
    }

    @Override
    void close();
}
