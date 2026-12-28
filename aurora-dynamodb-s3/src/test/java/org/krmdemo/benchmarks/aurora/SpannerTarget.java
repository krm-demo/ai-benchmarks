package org.krmdemo.benchmarks.aurora;

import com.google.cloud.Timestamp;
import com.google.cloud.spanner.DatabaseClient;
import com.google.cloud.spanner.DatabaseId;
import com.google.cloud.spanner.Key;
import com.google.cloud.spanner.Mutation;
import com.google.cloud.spanner.ResultSet;
import com.google.cloud.spanner.Spanner;
import com.google.cloud.spanner.SpannerOptions;
import com.google.cloud.spanner.Statement;
import com.google.cloud.spanner.Struct;
import com.google.cloud.spanner.StructReader;
import com.google.cloud.spanner.Value;
import org.krmdemo.benchmarks.aurora.model.Order;
import org.krmdemo.benchmarks.aurora.model.OrderStatus;
import org.krmdemo.benchmarks.aurora.model.OrderType;
import org.krmdemo.benchmarks.aurora.persistence.UuidV7Generator;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;

/**
 * Google Spanner: SQL over data that is replicated and split between machines. The table has the
 * shape of the Postgres row of a {@code VersionedEntity<Order>}: the envelope columns and the order
 * as {@code JSON}; the searched paths are generated columns with the indexes of the Postgres
 * migration ({@code infra/google/spanner.ddl}, which creates the database before the test).
 * <ul>
 *   <li>create is one commit with an insert, one round trip;</li>
 *   <li>update is {@code UPDATE … WHERE id = … AND version = …}: no row changed means another
 *       version, which is the optimistic lock. Update and delete are transactions of two round
 *       trips, the statement and the commit: Spanner has no one-trip autocommit for a statement
 *       that has to say how many rows it changed. The client library itself repeats a transaction
 *       that Spanner aborted;</li>
 *   <li>load is a read by key, a search a strong read through an index that the query names: the
 *       database is new in every run, and has no statistics to choose by;</li>
 *   <li>the newest order of every user is {@code ANY_VALUE(… HAVING MAX …)} with {@code GROUP BY},
 *       the counterpart of {@code DISTINCT ON}.</li>
 * </ul>
 */
final class SpannerTarget implements BenchTarget {

    private static final List<String> COLUMNS = List.of("id", "version", "created_at", "last_updated_at", "payload");
    private static final String SELECT = "SELECT " + String.join(", ", COLUMNS) + " FROM orders@{FORCE_INDEX=";

    private final Spanner spanner;
    private final DatabaseClient db;
    private final String where;
    private final JsonMapper json = JsonMapper.builder().build();
    private final UuidV7Generator ids = new UuidV7Generator();

    SpannerTarget(Spanner spanner, DatabaseId id, String where) {
        this.spanner = spanner;
        this.db = spanner.getDatabaseClient(id);
        this.where = where;
    }

    /**
     * A database by its full name, {@code projects/…/instances/…/databases/…}, with the schema in it.
     * Signs in with Google's Application Default Credentials.
     */
    static SpannerTarget remote(String database) {
        DatabaseId id = DatabaseId.of(database);
        Spanner spanner = SpannerOptions.newBuilder()
                .setProjectId(id.getInstanceId().getProject())
                .setBuiltInMetricsEnabled(false)       // no metrics of the client to Cloud Monitoring: the account may not
                .build().getService();
        return new SpannerTarget(spanner, id,
                "Google Spanner, Standard edition, 100 processing units (a tenth of a node), us-east4");
    }

    @Override public String name() { return "spanner"; }
    @Override public Kind kind() { return Kind.CLOUD; }

    @Override
    public String about() {
        return where + ", the order as JSON with generated columns for the searches";
    }

    @Override
    public void ping() {
        try (ResultSet rs = db.singleUse().executeQuery(Statement.of("SELECT 1"))) {
            rs.next();
        }
    }

    @Override
    public Order create(Order order) {
        if (order.orderId() != null || order.version() != null) {
            throw new IllegalArgumentException("orderId and version must be null when creating a order");
        }
        Instant now = now();
        UUID id = ids.next(now.toEpochMilli());
        db.writeAtLeastOnce(List.of(Mutation.newInsertBuilder("orders")
                .set("id").to(id.toString())
                .set("version").to(1L)
                .set("created_at").to(timestamp(now))
                .set("last_updated_at").to(timestamp(now))
                .set("payload").to(Value.json(payloadOf(order)))
                .build()));
        return order.withEnvelope(id, utc(now), utc(now), 1);
    }

    @Override
    public Optional<Order> load(UUID orderId) {
        Struct row = db.singleUse().readRow("orders", Key.of(orderId.toString()), COLUMNS);
        return Optional.ofNullable(row).map(this::toOrder);
    }

    @Override
    public Order update(Order order) {
        Instant now = now();
        long changed = change(Statement.newBuilder("""
                        UPDATE orders SET version = version + 1, last_updated_at = @now, payload = @payload
                         WHERE id = @id AND version = @version""")
                .bind("now").to(timestamp(now))
                .bind("payload").to(Value.json(payloadOf(order)))
                .bind("id").to(order.orderId().toString())
                .bind("version").to((long) order.version())
                .build());
        if (changed != 1) {
            throw new IllegalStateException("version " + order.version() + " of " + order.orderId() + " is not the stored one");
        }
        return order.withEnvelope(order.orderId(), order.createdAt(), utc(now), order.version() + 1);
    }

    @Override
    public boolean delete(UUID orderId) {
        return change(Statement.newBuilder("DELETE FROM orders WHERE id = @id")
                .bind("id").to(orderId.toString()).build()) > 0;
    }

    @Override
    public Optional<Order> lookup(String userId, OrderType orderType) {
        return list(Statement.newBuilder(SELECT + "idx_orders_user_type}"
                        + " WHERE user_id = @user AND order_type = @type AND order_status != 'CANCELLED'"
                        + " ORDER BY last_updated_at DESC LIMIT 1")
                .bind("user").to(userId).bind("type").to(orderType.name()).build()).stream().findFirst();
    }

    @Override
    public List<Order> byUser(String userId, OrderStatus status) {
        Statement.Builder q = Statement.newBuilder(SELECT + "idx_orders_user_type} WHERE user_id = @user"
                + (status == null ? "" : " AND order_status = @status") + " ORDER BY id DESC LIMIT 50")
                .bind("user").to(userId);
        if (status != null) {
            q.bind("status").to(status.name());
        }
        return list(q.build());
    }

    @Override
    public List<Order> byAccount(String accountId) {
        return list(Statement.newBuilder(SELECT + "idx_orders_account}"
                        + " WHERE account_id = @account ORDER BY id DESC LIMIT 50")
                .bind("account").to(accountId).build());
    }

    @Override
    public OptionalInt latestOrderPerUser(String userIdPrefix) {
        int users = 0;
        try (ResultSet rs = db.singleUse().executeQuery(Statement.newBuilder("""
                        SELECT user_id, ANY_VALUE(id HAVING MAX last_updated_at) AS id
                          FROM orders WHERE STARTS_WITH(user_id, @prefix) GROUP BY user_id""")
                .bind("prefix").to(userIdPrefix).build())) {
            while (rs.next()) {
                users++;
            }
        }
        return OptionalInt.of(users);
    }

    @Override
    public List<OrderPoller> pollers() {
        return List.of(new OrderPoller.Spanner(db, COLUMNS, this::toOrder));
    }

    @Override
    public void close() {
        spanner.close();
    }

    /** One statement in a transaction of its own; returns how many rows it changed. */
    private long change(Statement statement) {
        Long rows = db.readWriteTransaction().run(tx -> tx.executeUpdate(statement));
        return rows == null ? 0 : rows;
    }

    // ---------------------------------------------------------------- mapping

    private List<Order> list(Statement query) {
        List<Order> orders = new ArrayList<>();
        try (ResultSet rs = db.singleUse().executeQuery(query)) {
            while (rs.next()) {
                orders.add(toOrder(rs));
            }
        }
        return orders;
    }

    private String payloadOf(Order order) {
        return json.writeValueAsString(order.payload());
    }

    private Order toOrder(StructReader row) {
        return json.readValue(row.getJson("payload"), Order.class).withEnvelope(UUID.fromString(row.getString("id")),
                utc(instant(row.getTimestamp("created_at"))), utc(instant(row.getTimestamp("last_updated_at"))),
                row.getLong("version"));
    }

    /** Milliseconds, as in the other targets. */
    private static Instant now() {
        return Instant.now().truncatedTo(ChronoUnit.MILLIS);
    }

    private static Timestamp timestamp(Instant i) {
        return Timestamp.ofTimeSecondsAndNanos(i.getEpochSecond(), i.getNano());
    }

    private static Instant instant(Timestamp t) {
        return Instant.ofEpochSecond(t.getSeconds(), t.getNanos());
    }

    private static LocalDateTime utc(Instant i) {
        return LocalDateTime.ofInstant(i, ZoneOffset.UTC);
    }
}
