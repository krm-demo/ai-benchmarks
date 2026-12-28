package org.krmdemo.benchmarks.aurora;

import com.zaxxer.hikari.HikariDataSource;
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import org.krmdemo.benchmarks.aurora.persistence.jdbc.SqlDialect;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.util.List;
import java.util.OptionalInt;
import java.util.UUID;

/** Postgres: the embedded one, or Aurora PostgreSQL. Its table is {@code schema.sql}. */
final class PostgresTarget extends SqlTarget {

    private final String about;
    private final EmbeddedPostgres embedded;

    private PostgresTarget(String name, String about, EmbeddedPostgres embedded, HikariDataSource pool,
                           Duration firstConnect) {
        super(name, embedded != null ? Kind.LOCAL : Kind.CLOUD, new SqlDialect.Postgres(), pool, firstConnect);
        this.embedded = embedded;
        new ResourceDatabasePopulator(new ClassPathResource("schema.sql")).execute(pool);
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

    @Override public String about() { return about; }

    @Override
    public void analyze() {
        jdbc.sql("ANALYZE orders").update();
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
        return List.of(new OrderPoller.Postgres(pool, json, OrderPoller.Locking.SKIP_LOCKED),
                new OrderPoller.Postgres(pool, json, OrderPoller.Locking.WAIT));
    }

    @Override
    public void close() {
        super.close();
        if (embedded != null) {
            try {
                embedded.close();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
    }
}
