package org.krmdemo.benchmarks.aurora;

import com.zaxxer.hikari.HikariDataSource;
import org.krmdemo.benchmarks.aurora.persistence.jdbc.SqlDialect;
import org.testcontainers.mysql.MySQLContainer;

import java.time.Duration;

/**
 * MySQL: Aurora MySQL in the cloud, a MySQL 8.0 in Docker (Testcontainers) as its local twin.
 * The table has the shape of the Postgres row of a {@code VersionedEntity<Order>}: the envelope
 * columns and the order as {@code JSON}. MySQL cannot index an expression on JSON as simply as
 * Postgres, so the paths that the searches need are virtual generated columns
 * ({@code payload ->> '$.userId'} and so on, computed from the JSON, not stored twice), with the
 * indexes of the Postgres migration on them. The id is the UUIDv7 as {@code BINARY(16)}: in
 * that order the bytes sort by creation time, like Postgres' {@code UUID}.
 */
final class MySqlTarget extends SqlTarget {

    /** The local twin: MySQL 8.0, what Aurora MySQL 3 is compatible with. */
    static final String DOCKER_IMAGE = "mysql:8.0";

    private final String about;
    private final MySQLContainer container;

    private MySqlTarget(String name, Kind kind, String where, MySQLContainer container,
                        HikariDataSource pool, Duration firstConnect) {
        super(name, kind, new SqlDialect.MySql(), pool, firstConnect);
        this.container = container;
        jdbc.sql("""
                CREATE TABLE IF NOT EXISTS orders (
                    id                  BINARY(16)  PRIMARY KEY,
                    version             INT         NOT NULL CHECK (version >= 1),
                    last_updated_at     DATETIME(3) NOT NULL,
                    last_updated_reason TEXT,
                    payload             JSON        NOT NULL,
                    user_id      VARCHAR(100) AS (payload ->> '$.userId') VIRTUAL,
                    order_type   VARCHAR(40)  AS (payload ->> '$.orderType') VIRTUAL,
                    order_status VARCHAR(40)  AS (payload ->> '$.orderStatus') VIRTUAL,
                    account_id   VARCHAR(100) AS (payload ->> '$.accountInfo.accountId') VIRTUAL,
                    address_id   VARCHAR(100) AS (payload ->> '$.shippingInfo.addressId') VIRTUAL,
                    INDEX idx_orders_user_type (user_id, order_type),
                    INDEX idx_orders_status (order_status),
                    INDEX idx_orders_account (account_id),
                    INDEX idx_orders_address (address_id)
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
    static MySqlTarget docker(int connections) {
        long t0 = System.nanoTime();
        MySQLContainer c = new MySQLContainer(DOCKER_IMAGE).withDatabaseName("benchdb");
        c.start();
        try {
            return new MySqlTarget("docker-mysql", Kind.LOCAL, "MySQL in Docker (Testcontainers) on this machine", c,
                    Pools.jdbc("docker-mysql", c.getJdbcUrl(), c.getUsername(), c.getPassword(), connections),
                    Duration.ofNanos(System.nanoTime() - t0));
        } catch (RuntimeException e) {
            c.stop();
            throw new IllegalStateException("docker-mysql: " + e.getMessage(), e);
        }
    }

    /**
     * A MySQL over the network, for example Aurora MySQL Serverless v2. A paused Aurora resumes on
     * the first connection, so this retries for up to {@code wait}.
     */
    static MySqlTarget remote(String name, String url, String user, String password, Duration wait,
                              int connections) {
        Duration took = Pools.awaitConnection(name, url, user, password, wait);
        return new MySqlTarget(name, Kind.CLOUD, "remote " + url.replaceAll("\\?.*", ""), null,
                Pools.jdbc(name, url, user, password, connections), took);
    }

    @Override public String about() { return about; }

    @Override
    public void analyze() {
        jdbc.sql("ANALYZE TABLE orders").query().listOfRows();
    }

    @Override
    public void close() {
        try {
            super.close();
        } finally {
            if (container != null) {
                container.stop();
            }
        }
    }
}
