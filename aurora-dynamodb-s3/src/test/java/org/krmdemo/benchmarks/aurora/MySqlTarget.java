package org.krmdemo.benchmarks.aurora;

import org.krmdemo.benchmarks.aurora.model.Order;
import org.krmdemo.benchmarks.aurora.model.OrderStatus;
import org.krmdemo.benchmarks.aurora.model.OrderType;
import org.krmdemo.benchmarks.aurora.persistence.UuidV7Generator;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.testcontainers.mysql.MySQLContainer;
import tools.jackson.databind.json.JsonMapper;

import java.nio.ByteBuffer;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;

/**
 * MySQL: Aurora MySQL in the cloud, a MySQL 8.0 in Docker (Testcontainers) as its local twin.
 * The table has the shape of the Postgres row of a {@code VersionedEntity<Order>}: the envelope
 * columns and the order as {@code JSON}. MySQL cannot index an expression on JSON as simply as
 * Postgres, so the paths that the searches need are virtual generated columns
 * ({@code payload ->> '$.userId'} and so on, computed from the JSON, not stored twice), with the
 * indexes of the Postgres migration on them. The id is the UUIDv7 as {@code BINARY(16)}: in
 * that order the bytes sort by creation time, like Postgres' {@code UUID}.
 */
final class MySqlTarget implements BenchTarget {

    /** The local twin: MySQL 8.0, what Aurora MySQL 3 is compatible with. */
    static final String DOCKER_IMAGE = "mysql:8.0";

    private static final String COLUMNS = "id, version, created_at, last_updated_at, payload ";

    private final String name;
    private final Kind kind;
    private final String about;
    private final MySQLContainer container;
    private final SingleConnectionDataSource single;
    private final JdbcClient jdbc;
    private final JsonMapper json = JsonMapper.builder().build();
    private final UuidV7Generator ids = new UuidV7Generator();
    /** How long the first connection took (an Aurora that paused itself wakes up for it). */
    final Duration firstConnect;

    private MySqlTarget(String name, Kind kind, String where, MySQLContainer container,
                        Connection connection, Duration firstConnect) {
        this.name = name;
        this.kind = kind;
        this.container = container;
        this.firstConnect = firstConnect;
        this.single = new SingleConnectionDataSource(connection, true);
        this.jdbc = JdbcClient.create(single);
        jdbc.sql("""
                CREATE TABLE IF NOT EXISTS orders (
                    id                  BINARY(16)  PRIMARY KEY,
                    version             INT         NOT NULL CHECK (version >= 1),
                    created_at          DATETIME(3) NOT NULL,
                    last_updated_at     DATETIME(3) NOT NULL,
                    last_updated_reason TEXT,
                    payload             JSON        NOT NULL,
                    user_id      VARCHAR(100) AS (payload ->> '$.userId') VIRTUAL,
                    order_type   VARCHAR(40)  AS (payload ->> '$.orderType') VIRTUAL,
                    order_status VARCHAR(40)  AS (payload ->> '$.orderStatus') VIRTUAL,
                    dda_acc_num  VARCHAR(100) AS (payload ->> '$.ddaAccInfo.ddaAccNum') VIRTUAL,
                    inv_acc_num  VARCHAR(100) AS (payload ->> '$.invAccInfo.invAccNum') VIRTUAL,
                    INDEX idx_orders_user_type (user_id, order_type),
                    INDEX idx_orders_status (order_status),
                    INDEX idx_orders_dda_acc (dda_acc_num),
                    INDEX idx_orders_inv_acc (inv_acc_num)
                )""").update();
        String version = jdbc.sql("SELECT VERSION()").query(String.class).single();
        try {
            // only Aurora has it; plain MySQL answers with an error
            version += " (Aurora MySQL " + jdbc.sql("SELECT AURORA_VERSION()").query(String.class).single() + ")";
        } catch (org.springframework.dao.DataAccessException notAurora) {
            // plain MySQL
        }
        this.about = where + ", MySQL " + version;
    }

    /** MySQL 8.0 in Docker, started by Testcontainers (the caller checks that Docker is there). */
    static MySqlTarget docker() {
        long t0 = System.nanoTime();
        MySQLContainer c = new MySQLContainer(DOCKER_IMAGE).withDatabaseName("benchdb");
        c.start();
        try {
            Connection conn = new DriverManagerDataSource(c.getJdbcUrl(), c.getUsername(), c.getPassword()).getConnection();
            return new MySqlTarget("docker-mysql", Kind.LOCAL, "MySQL in Docker (Testcontainers) on this machine",
                    c, conn, Duration.ofNanos(System.nanoTime() - t0));
        } catch (SQLException | RuntimeException e) {
            c.stop();
            throw new IllegalStateException("docker-mysql: " + e.getMessage(), e);
        }
    }

    /**
     * A MySQL over the network, for example Aurora MySQL Serverless v2. A paused Aurora resumes on
     * the first connection, so this retries for up to {@code wait}.
     */
    static MySqlTarget remote(String name, String url, String user, String password, Duration wait) {
        DriverManagerDataSource ds = new DriverManagerDataSource(url, user, password);
        long t0 = System.nanoTime();
        long deadline = t0 + wait.toNanos();
        SQLException last = null;
        while (System.nanoTime() < deadline) {
            try {
                Connection c = ds.getConnection();
                return new MySqlTarget(name, Kind.CLOUD, "remote " + url.replaceAll("\\?.*", ""), null, c,
                        Duration.ofNanos(System.nanoTime() - t0));
            } catch (SQLException e) {
                last = e;
                System.out.println("[" + name + "] not reachable yet: " + e.getMessage());
                try {
                    Thread.sleep(Duration.ofSeconds(5));
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(ie);
                }
            }
        }
        throw new IllegalStateException(name + ": no connection within " + wait, last);
    }

    @Override public String name() { return name; }
    @Override public Kind kind() { return kind; }
    @Override public String about() { return about; }

    @Override
    public void ping() {
        jdbc.sql("SELECT 1").query(Integer.class).single();
    }

    @Override
    public Order create(Order p) {
        if (p.orderId() != null || p.version() != null) {
            throw new IllegalArgumentException("orderId and version must be null when creating a order");
        }
        LocalDateTime now = now();
        UUID id = ids.next(now.toInstant(ZoneOffset.UTC).toEpochMilli());
        jdbc.sql("""
                        INSERT INTO orders (id, version, created_at, last_updated_at, last_updated_reason, payload)
                        VALUES (:id, 1, :now, :now, 'benchmark: create', :payload)""")
                .param("id", bytes(id)).param("now", now).param("payload", payloadOf(p))
                .update();
        return p.withEnvelope(id, now, now, 1);
    }

    @Override
    public Optional<Order> load(UUID orderId) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM orders WHERE id = :id")
                .param("id", bytes(orderId)).query(rows()).optional();
    }

    @Override
    public Order update(Order p) {
        LocalDateTime now = now();
        int n = jdbc.sql("""
                        UPDATE orders
                           SET version = version + 1, last_updated_at = :now,
                               last_updated_reason = 'benchmark: update', payload = :payload
                         WHERE id = :id AND version = :version""")
                .param("now", now).param("payload", payloadOf(p))
                .param("id", bytes(p.orderId())).param("version", p.version())
                .update();
        if (n != 1) {
            throw new IllegalStateException("version " + p.version() + " of " + p.orderId() + " is not the stored one");
        }
        return p.withEnvelope(p.orderId(), p.createdAt(), now, p.version() + 1);
    }

    @Override
    public boolean delete(UUID orderId) {
        return jdbc.sql("DELETE FROM orders WHERE id = :id").param("id", bytes(orderId)).update() > 0;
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
    public List<Order> byDdaAccount(String ddaAccNum) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM orders WHERE dda_acc_num = :dda ORDER BY id DESC LIMIT 50")
                .param("dda", ddaAccNum).query(rows()).list();
    }

    /** MySQL has no DISTINCT ON; a window function, as in H2. */
    @Override
    public OptionalInt latestOrderPerUser(String userIdPrefix) {
        return OptionalInt.of(jdbc.sql("""
                        SELECT id FROM (
                            SELECT id, ROW_NUMBER() OVER (PARTITION BY user_id ORDER BY last_updated_at DESC) AS n
                              FROM orders
                             WHERE user_id LIKE :prefix
                        ) AS ranked WHERE n = 1""")
                .param("prefix", userIdPrefix + "%")
                .query((rs, i) -> rs.getBytes(1)).list().size());
    }

    /** Orders of the users with the prefix that an earlier run left behind (it died half-way). */
    int deleteByUserPrefix(String userIdPrefix) {
        return jdbc.sql("DELETE FROM orders WHERE user_id LIKE :prefix")
                .param("prefix", userIdPrefix + "%").update();
    }

    @Override
    public void close() {
        try {
            single.destroy();
        } finally {
            if (container != null) {
                container.stop();
            }
        }
    }

    // ---------------------------------------------------------------- mapping

    /** DATETIME(3) keeps milliseconds: round here, so the returned order equals the stored one. */
    private static LocalDateTime now() {
        return LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MILLIS);
    }

    private String payloadOf(Order p) {
        return json.writeValueAsString(p.payload());
    }

    private RowMapper<Order> rows() {
        return (rs, i) -> json.readValue(rs.getString("payload"), Order.class).withEnvelope(
                uuid(rs.getBytes("id")),
                rs.getObject("created_at", LocalDateTime.class),
                rs.getObject("last_updated_at", LocalDateTime.class),
                rs.getLong("version"));
    }

    private static byte[] bytes(UUID id) {
        return ByteBuffer.allocate(16).putLong(id.getMostSignificantBits()).putLong(id.getLeastSignificantBits()).array();
    }

    private static UUID uuid(byte[] b) {
        ByteBuffer bb = ByteBuffer.wrap(b);
        return new UUID(bb.getLong(), bb.getLong());
    }
}
