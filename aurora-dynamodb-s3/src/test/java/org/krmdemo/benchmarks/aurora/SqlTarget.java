package org.krmdemo.benchmarks.aurora;

import com.zaxxer.hikari.HikariDataSource;
import org.krmdemo.benchmarks.aurora.model.Order;
import org.krmdemo.benchmarks.aurora.model.OrderSearchCriteria;
import org.krmdemo.benchmarks.aurora.model.OrderStatus;
import org.krmdemo.benchmarks.aurora.model.OrderType;
import org.krmdemo.benchmarks.aurora.persistence.jdbc.OrderTable;
import org.krmdemo.benchmarks.aurora.persistence.jdbc.SqlDialect;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;

/**
 * A relational database through {@link OrderTable}, the persistence code under test, over a pool of
 * already open connections ({@link Pools#jdbc}): the numbers are the database and the network, not the
 * handshakes of new connections. Postgres, MySQL and H2 run the same statements; each of the three
 * classes below has only its table, how it is started, and its {@link SqlDialect}.
 */
abstract class SqlTarget implements BenchTarget {

    private final String name;
    private final Kind kind;
    private final String userId;
    private final OrderTable orders;
    final HikariDataSource pool;
    final JdbcClient jdbc;
    final SqlDialect dialect;
    final JsonMapper json = JsonMapper.builder().build();
    /** How long the first connection took (an Aurora that paused itself wakes up for it). */
    final Duration firstConnect;

    SqlTarget(String name, Kind kind, SqlDialect dialect, HikariDataSource pool, Duration firstConnect) {
        this.name = name;
        this.kind = kind;
        this.dialect = dialect;
        this.pool = pool;
        this.firstConnect = firstConnect;
        this.jdbc = JdbcClient.create(pool);
        this.orders = new OrderTable(dialect, jdbc, json, Clock.systemUTC());
        this.userId = dialect.field("user_id", "userId");
    }

    @Override public final String name() { return name; }
    @Override public final Kind kind() { return kind; }

    @Override
    public final void ping() {
        jdbc.sql("SELECT 1").query(Integer.class).single();
    }

    @Override
    public final Order create(Order order) {
        return orders.save(order, "benchmark: create");
    }

    @Override
    public final Optional<Order> load(UUID orderId) {
        return orders.load(orderId);
    }

    @Override
    public final Order update(Order order) {
        return orders.save(order, "benchmark: update");
    }

    @Override
    public final boolean delete(UUID orderId) {
        return orders.delete(orderId);
    }

    @Override
    public final Optional<Order> lookup(String userId, OrderType orderType) {
        return orders.lookup(userId, orderType);
    }

    @Override
    public final List<Order> byUser(String userId, OrderStatus status) {
        return orders.search(OrderSearchCriteria.ofUser(userId, status));
    }

    @Override
    public final List<Order> byAccount(String accountId) {
        return orders.search(OrderSearchCriteria.ofAccount(accountId));
    }

    /**
     * The portable way: a window function numbers the orders of each user, and the first one stays.
     * Postgres has its own ({@link PostgresTarget#latestOrderPerUser}).
     */
    @Override
    public OptionalInt latestOrderPerUser(String userIdPrefix) {
        return OptionalInt.of(jdbc.sql("SELECT id FROM (SELECT id, ROW_NUMBER() OVER (PARTITION BY " + userId
                        + " ORDER BY last_updated_at DESC) AS n FROM orders WHERE " + userId + " LIKE :prefix) AS ranked WHERE n = 1")
                .param("prefix", userIdPrefix + "%")
                .query((row, i) -> dialect.id(row, "id")).list().size());
    }

    /** A transaction for every batch; Postgres can do it in one statement. */
    @Override
    public List<OrderPoller> pollers() {
        return List.of(new OrderPoller.SqlTransaction(pool, dialect, json, OrderPoller.Locking.SKIP_LOCKED),
                new OrderPoller.SqlTransaction(pool, dialect, json, OrderPoller.Locking.WAIT));
    }

    /** Orders of the users with the prefix that an earlier run left behind (it died half-way). */
    final int deleteByUserPrefix(String userIdPrefix) {
        return jdbc.sql("DELETE FROM orders WHERE " + userId + " LIKE :prefix")
                .param("prefix", userIdPrefix + "%").update();
    }

    @Override
    public void close() {
        pool.close();
    }
}
