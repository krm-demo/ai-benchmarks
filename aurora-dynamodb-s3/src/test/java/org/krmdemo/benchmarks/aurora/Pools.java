package org.krmdemo.benchmarks.aurora;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import software.amazon.awssdk.http.apache.ApacheHttpClient;
import software.amazon.awssdk.http.SdkHttpClient;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Duration;

/**
 * The connections of the targets. The sequential phase uses one of them; the parallel phase as
 * many as it has threads, so no thread waits for another one's connection.
 */
final class Pools {

    private Pools() {
    }

    /** A JDBC pool of exactly {@code size} connections, all opened at once. */
    static HikariDataSource jdbc(String name, String url, String user, String password, int size) {
        HikariConfig c = new HikariConfig();
        c.setPoolName(name);
        c.setJdbcUrl(url);
        c.setUsername(user);
        c.setPassword(password);
        c.setMaximumPoolSize(size);
        c.setMinimumIdle(size);
        c.setConnectionTimeout(Duration.ofMinutes(1).toMillis());
        return new HikariDataSource(c);
    }

    /**
     * Waits until the database answers: a paused Aurora resumes on the first connection (about
     * 15 seconds), so this retries for up to {@code wait}. Returns how long that took.
     */
    static Duration awaitConnection(String name, String url, String user, String password, Duration wait) {
        long t0 = System.nanoTime();
        long deadline = t0 + wait.toNanos();
        SQLException last = null;
        while (System.nanoTime() < deadline) {
            try (Connection ignored = DriverManager.getConnection(url, user, password)) {
                return Duration.ofNanos(System.nanoTime() - t0);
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

    /** The HTTP client of an AWS SDK client, with {@code connections} kept-alive connections. */
    static SdkHttpClient http(int connections) {
        return ApacheHttpClient.builder().maxConnections(connections).build();
    }
}
