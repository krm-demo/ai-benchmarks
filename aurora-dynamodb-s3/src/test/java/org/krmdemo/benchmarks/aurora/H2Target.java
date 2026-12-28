package org.krmdemo.benchmarks.aurora;

import org.krmdemo.benchmarks.aurora.model.Order;
import org.krmdemo.benchmarks.aurora.model.OrderStatus;
import org.krmdemo.benchmarks.aurora.model.OrderType;
import org.krmdemo.benchmarks.aurora.persistence.UuidV7Generator;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import com.zaxxer.hikari.HikariDataSource;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;

/**
 * H2 in memory, in this JVM. It cannot run the Postgres code (JSONB, {@code ->>}, its schema.sql)
 * so it has its own table, built like the DynamoDB item: the fields that the
 * searches need are columns with indexes, the order is next to them as JSON. That H2 needs its
 * own schema and queries is the reason the tests of the real code use Zonky, a real Postgres.
 */
final class H2Target implements BenchTarget {

    private static final String COLUMNS =
            "id, version, created_at, last_updated_at, CAST(payload AS VARCHAR) AS payload ";

    private final HikariDataSource ds;
    private final JdbcClient jdbc;
    private final JsonMapper json = JsonMapper.builder().build();
    private final UuidV7Generator ids = new UuidV7Generator();
    final Duration firstConnect;

    /** {@code connections}: the pool of the parallel phase (H2 in memory takes many at once). */
    H2Target(int connections) {
        long t0 = System.nanoTime();
        this.ds = Pools.jdbc("h2", "jdbc:h2:mem:orders;DB_CLOSE_DELAY=-1", "sa", "", connections);
        this.jdbc = JdbcClient.create(ds);
        jdbc.sql("""
                CREATE TABLE orders (
                    id              UUID PRIMARY KEY,
                    version         BIGINT       NOT NULL,
                    created_at      TIMESTAMP(3) NOT NULL,
                    last_updated_at TIMESTAMP(3) NOT NULL,
                    user_id         VARCHAR(100) NOT NULL,
                    order_type       VARCHAR(40)  NOT NULL,
                    order_status     VARCHAR(40)  NOT NULL,
                    account_id      VARCHAR(100) NOT NULL,
                    payload         JSON         NOT NULL
                )""").update();
        jdbc.sql("CREATE INDEX order_by_user ON orders (user_id, id)").update();
        jdbc.sql("CREATE INDEX order_by_account ON orders (account_id, id)").update();
        this.firstConnect = Duration.ofNanos(System.nanoTime() - t0);
    }

    @Override public String name() { return "h2"; }
    @Override public Kind kind() { return Kind.LOCAL; }

    @Override
    public String about() {
        return "H2 " + jdbc.sql("SELECT H2VERSION()").query(String.class).single()
                + " in memory, in the JVM of the test; its own table (columns + JSON), not the Postgres schema";
    }

    @Override
    public void ping() {
        jdbc.sql("SELECT 1").query(Integer.class).single();
    }

    @Override
    public void analyze() {
        jdbc.sql("ANALYZE").update();
    }

    @Override
    public Order create(Order p) {
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        UUID id = ids.next(now.toInstant(ZoneOffset.UTC).toEpochMilli());
        jdbc.sql("""
                        INSERT INTO orders
                            (id, version, created_at, last_updated_at, user_id, order_type, order_status, account_id, payload)
                        VALUES (:id, 1, :now, :now, :user, :type, :status, :acc, :payload FORMAT JSON)""")
                .param("id", id).param("now", now)
                .param("user", p.userId()).param("type", p.orderType().name()).param("status", p.orderStatus().name())
                .param("acc", p.accountInfo().accountId()).param("payload", payloadOf(p))
                .update();
        return withEnvelope(p, id, now, now, 1);
    }

    @Override
    public Optional<Order> load(UUID orderId) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM orders WHERE id = :id")
                .param("id", orderId).query(rows()).optional();
    }

    @Override
    public Order update(Order p) {
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        int n = jdbc.sql("""
                        UPDATE orders
                           SET version = version + 1, last_updated_at = :now,
                               order_type = :type, order_status = :status, account_id = :acc,
                               payload = :payload FORMAT JSON
                         WHERE id = :id AND version = :version""")
                .param("now", now).param("type", p.orderType().name()).param("status", p.orderStatus().name())
                .param("acc", p.accountInfo().accountId()).param("payload", payloadOf(p))
                .param("id", p.orderId()).param("version", p.version())
                .update();
        if (n != 1) {
            throw new IllegalStateException("version " + p.version() + " of " + p.orderId() + " is not the stored one");
        }
        return withEnvelope(p, p.orderId(), p.createdAt(), now, p.version() + 1);
    }

    @Override
    public boolean delete(UUID orderId) {
        return jdbc.sql("DELETE FROM orders WHERE id = :id").param("id", orderId).update() > 0;
    }

    @Override
    public Optional<Order> lookup(String userId, OrderType orderType) {
        return jdbc.sql("SELECT " + COLUMNS + """
                         FROM orders
                         WHERE user_id = :user AND order_type = :type AND order_status <> 'CANCELLED'
                         ORDER BY last_updated_at DESC LIMIT 1""")
                .param("user", userId).param("type", orderType.name())
                .query(rows()).optional();
    }

    @Override
    public List<Order> byUser(String userId, OrderStatus status) {
        String where = status == null ? "" : " AND order_status = :status";
        var q = jdbc.sql("SELECT " + COLUMNS + " FROM orders WHERE user_id = :user" + where
                + " ORDER BY id DESC LIMIT 50").param("user", userId);
        if (status != null) {
            q = q.param("status", status.name());
        }
        return q.query(rows()).list();
    }

    @Override
    public List<Order> byAccount(String accountId) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM orders WHERE account_id = :acc ORDER BY id DESC LIMIT 50")
                .param("acc", accountId).query(rows()).list();
    }

    /**
     * H2 has no {@code DISTINCT ON} (Postgres has it, few others do): the portable way is a
     * window function that numbers the orders of each user and keeps the first.
     */
    @Override
    public OptionalInt latestOrderPerUser(String userIdPrefix) {
        return OptionalInt.of(jdbc.sql("""
                        SELECT id FROM (
                            SELECT id, ROW_NUMBER() OVER (PARTITION BY user_id ORDER BY last_updated_at DESC) AS n
                              FROM orders
                             WHERE user_id LIKE :prefix
                        ) WHERE n = 1""")
                .param("prefix", userIdPrefix + "%")
                .query(UUID.class).list().size());
    }

    @Override
    public List<OrderPoller> pollers() {
        return List.of(new OrderPoller.SqlTransaction(ds, COLUMNS, rows(), id -> id, OrderPoller.Locking.SKIP_LOCKED),
                new OrderPoller.SqlTransaction(ds, COLUMNS, rows(), id -> id, OrderPoller.Locking.WAIT));
    }

    @Override
    public void close() {
        jdbc.sql("SHUTDOWN").update();
        ds.close();
    }

    // ---------------------------------------------------------------- mapping

    private String payloadOf(Order p) {
        return json.writeValueAsString(p.payload());
    }

    private RowMapper<Order> rows() {
        return (rs, i) -> withEnvelope(json.readValue(rs.getString("payload"), Order.class),
                rs.getObject("id", UUID.class),
                rs.getObject("created_at", LocalDateTime.class),
                rs.getObject("last_updated_at", LocalDateTime.class),
                rs.getLong("version"));
    }

    private static Order withEnvelope(Order p, UUID id, LocalDateTime created,
                                                 LocalDateTime updated, long version) {
        return p.withEnvelope(id, created, updated, version);
    }
}
