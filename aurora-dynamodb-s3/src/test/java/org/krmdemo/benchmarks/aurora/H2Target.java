package org.krmdemo.benchmarks.aurora;

import org.krmdemo.benchmarks.aurora.persistence.jdbc.SqlDialect;

import java.time.Duration;

/**
 * H2 in memory, in this JVM. It cannot run the schema of Postgres (JSONB, {@code ->>}), so it has its own
 * table: the envelope, the order as JSON, and next to it the fields that the searches need, as columns
 * with indexes. That H2 needs its own schema is the reason the tests of the real code use Zonky, a real
 * Postgres.
 */
final class H2Target extends SqlTarget {

    /** {@code connections}: the pool of the parallel phase (H2 in memory takes many at once). */
    H2Target(int connections) {
        this(connections, System.nanoTime());
    }

    private H2Target(int connections, long t0) {
        super("h2", Kind.LOCAL, new SqlDialect.H2(),
                Pools.jdbc("h2", "jdbc:h2:mem:orders;DB_CLOSE_DELAY=-1", "sa", "", connections),
                Duration.ofNanos(System.nanoTime() - t0));
        jdbc.sql("""
                CREATE TABLE orders (
                    id                  UUID PRIMARY KEY,
                    version             INTEGER      NOT NULL,
                    last_updated_at     TIMESTAMP(3) NOT NULL,
                    last_updated_reason VARCHAR,
                    user_id             VARCHAR(100) NOT NULL,
                    order_type          VARCHAR(40)  NOT NULL,
                    order_status        VARCHAR(40)  NOT NULL,
                    account_id          VARCHAR(100) NOT NULL,
                    payload             JSON         NOT NULL
                )""").update();
        jdbc.sql("CREATE INDEX order_by_user ON orders (user_id, id)").update();
        jdbc.sql("CREATE INDEX order_by_account ON orders (account_id, id)").update();
    }

    @Override
    public String about() {
        return "H2 " + jdbc.sql("SELECT H2VERSION()").query(String.class).single()
                + " in memory, in the JVM of the test; its own table (columns + JSON), not the Postgres schema";
    }

    @Override
    public void analyze() {
        jdbc.sql("ANALYZE").update();
    }

    @Override
    public void close() {
        jdbc.sql("SHUTDOWN").update();
        super.close();
    }
}
