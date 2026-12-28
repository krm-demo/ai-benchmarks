package org.krmdemo.benchmarks.aurora;

import com.zaxxer.hikari.HikariDataSource;
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import org.krmdemo.benchmarks.aurora.model.Order;
import org.krmdemo.benchmarks.aurora.model.OrderSearchCriteria;
import org.krmdemo.benchmarks.aurora.model.OrderStatus;
import org.krmdemo.benchmarks.aurora.model.OrderType;
import org.krmdemo.benchmarks.aurora.persistence.jdbc.OrderJdbcClient;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;

/**
 * Postgres through {@link OrderJdbcClient}, the persistence code under test, over a pool of
 * already open connections ({@link Pools#jdbc}): the numbers are the database and the network,
 * not the handshakes of new connections. The sequential phase uses one of them.
 */
final class PostgresTarget implements BenchTarget {

    private final String name;
    private final String about;
    private final EmbeddedPostgres embedded;
    private final HikariDataSource pool;
    private final JdbcClient jdbc;
    private final OrderJdbcClient orders;
    /** How long the first connection took (an Aurora that paused itself wakes up for it). */
    final Duration firstConnect;

    private PostgresTarget(String name, String about, EmbeddedPostgres embedded, HikariDataSource pool,
                           Duration firstConnect) {
        this.name = name;
        this.embedded = embedded;
        this.pool = pool;
        this.firstConnect = firstConnect;
        new ResourceDatabasePopulator(new ClassPathResource("schema.sql")).execute(pool);
        this.jdbc = JdbcClient.create(pool);
        this.orders = new OrderJdbcClient(jdbc, JsonMapper.builder().build(), Clock.systemUTC());
        this.about = about + ", " + jdbc.sql("SELECT version()").query(String.class).single();
    }

    /** Zonky: a real Postgres started in-process, on this machine; {@code connections} for the parallel phase. */
    static PostgresTarget embedded(int connections) {
        try {
            long t0 = System.nanoTime();
            EmbeddedPostgres pg = EmbeddedPostgres.start();
            HikariDataSource pool = Pools.jdbc("embedded-postgres", pg.getJdbcUrl("postgres", "postgres"),
                    "postgres", "postgres", connections);
            return new PostgresTarget("embedded-postgres", "Zonky EmbeddedPostgres on the runner", pg, pool,
                    Duration.ofNanos(System.nanoTime() - t0));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * A Postgres over the network, for example Aurora Serverless v2. A paused Aurora resumes on
     * the first connection, which takes about 15 seconds, so this waits for up to {@code wait}.
     */
    static PostgresTarget remote(String name, String url, String user, String password, Duration wait,
                                 int connections) {
        Duration took = Pools.awaitConnection(name, url, user, password, wait);
        return new PostgresTarget(name, "remote " + url.replaceAll("\\?.*", ""), null,
                Pools.jdbc(name, url, user, password, connections), took);
    }

    @Override public String name() { return name; }
    @Override public Kind kind() { return embedded != null ? Kind.LOCAL : Kind.CLOUD; }
    @Override public String about() { return about; }

    @Override
    public void ping() {
        jdbc.sql("SELECT 1").query(Integer.class).single();
    }

    @Override
    public void analyze() {
        jdbc.sql("ANALYZE orders").update();
    }

    @Override
    public Order create(Order order) {
        return orders.save(order, "benchmark: create");
    }

    @Override
    public Optional<Order> load(UUID orderId) {
        return orders.load(orderId);
    }

    @Override
    public Order update(Order order) {
        return orders.save(order, "benchmark: update");
    }

    @Override
    public boolean delete(UUID orderId) {
        return orders.delete(orderId);
    }

    @Override
    public Optional<Order> lookup(String userId, OrderType orderType) {
        return orders.lookup(userId, orderType);
    }

    @Override
    public List<Order> byUser(String userId, OrderStatus status) {
        return orders.search(OrderSearchCriteria.ofUser(userId, status));
    }

    @Override
    public List<Order> byAccount(String accountId) {
        return orders.search(OrderSearchCriteria.ofAccount(accountId));
    }

    /** {@code DISTINCT ON}: one row per user, the first in the ORDER BY, in one pass. */
    @Override
    public OptionalInt latestOrderPerUser(String userIdPrefix) {
        List<UUID> ids = jdbc.sql("""
                        SELECT DISTINCT ON (payload ->> 'userId') id
                          FROM orders
                         WHERE payload ->> 'userId' LIKE :prefix
                         ORDER BY payload ->> 'userId', last_updated_at DESC""")
                .param("prefix", userIdPrefix + "%")
                .query(UUID.class)
                .list();
        return OptionalInt.of(ids.size());
    }

    @Override
    public List<OrderPoller> pollers() {
        JsonMapper json = JsonMapper.builder().build();
        return List.of(new OrderPoller.Postgres(pool, json, OrderPoller.Locking.SKIP_LOCKED),
                new OrderPoller.Postgres(pool, json, OrderPoller.Locking.WAIT));
    }

    /** Removes what an earlier run left behind, for example after a failure. */
    int deleteByUserPrefix(String userIdPrefix) {
        return jdbc.sql("DELETE FROM orders WHERE payload ->> 'userId' LIKE :prefix")
                .param("prefix", userIdPrefix + "%").update();
    }

    @Override
    public void close() {
        pool.close();
        if (embedded != null) {
            try {
                embedded.close();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
    }
}
