package org.krmdemo.benchmarks.aurora;

import com.mongodb.ConnectionString;
import com.mongodb.ErrorCategory;
import com.mongodb.MongoClientSettings;
import com.mongodb.MongoWriteException;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoDatabase;
import com.mongodb.client.model.Accumulators;
import com.mongodb.client.model.Aggregates;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.Indexes;
import com.mongodb.client.model.Sorts;
import com.mongodb.client.model.Updates;
import de.flapdoodle.commons.reverse.TransitionWalker;
import de.flapdoodle.embed.mongo.commands.ServerAddress;
import de.flapdoodle.embed.mongo.distribution.Version;
import de.flapdoodle.embed.mongo.transitions.Mongod;
import de.flapdoodle.embed.mongo.transitions.RunningMongodProcess;
import org.bson.Document;
import org.bson.UuidRepresentation;
import org.bson.conversions.Bson;
import org.bson.json.JsonMode;
import org.bson.json.JsonWriterSettings;
import org.krmdemo.benchmarks.aurora.model.Order;
import org.krmdemo.benchmarks.aurora.model.OrderStatus;
import org.krmdemo.benchmarks.aurora.model.OrderType;
import org.krmdemo.benchmarks.aurora.persistence.UuidV7Generator;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * MongoDB: one document per order in the collection {@code orders}, the same shape as the
 * Postgres row of a {@code VersionedEntity<Order>}:
 * <pre>
 * { _id: UUID (UUIDv7, so ordering by _id is ordering by creation time),
 *   version: 1, 2, …, createdAt: Date, lastUpdatedAt: Date,
 *   payload: { the order as a document, without its envelope fields } }
 * </pre>
 * The indexes are those of the Postgres migration, on the paths inside the payload:
 * {@code payload.userId + payload.orderType}, {@code payload.orderStatus},
 * {@code payload.accountInfo.accountId}, {@code payload.shippingInfo.addressId}.
 * <ul>
 *   <li>update is one {@code updateOne} whose filter has both the id and the expected version:
 *       nothing matched means another version, which is the optimistic lock;</li>
 *   <li>the newest order of every user is one aggregation ({@code $sort} + {@code $group}
 *       with {@code $first}), the counterpart of {@code DISTINCT ON}.</li>
 * </ul>
 * Two places: {@link #embedded()} starts a real {@code mongod} next to the test (Flapdoodle; the
 * binary is downloaded once into {@code ~/.embedmongo}, no Docker); {@link #remote} connects by
 * a connection string, for example to MongoDB Atlas.
 */
final class MongoTarget implements BenchTarget {

    /** The version of the local mongod; Atlas runs its own (shown in the report). */
    static final Version.Main EMBEDDED_VERSION = Version.Main.V8_0;

    private static final String DATABASE = "aurora_benchmark";
    private static final String COLLECTION = "orders";
    private static final JsonWriterSettings RELAXED = JsonWriterSettings.builder().outputMode(JsonMode.RELAXED).build();

    private final String name;
    private final Kind kind;
    private final String where;
    private final TransitionWalker.ReachedState<RunningMongodProcess> mongod;
    private final MongoClient client;
    private final MongoCollection<Document> orders;
    private final JsonMapper json = JsonMapper.builder().build();
    private final UuidV7Generator ids = new UuidV7Generator();

    private MongoTarget(String name, Kind kind, String where,
                        TransitionWalker.ReachedState<RunningMongodProcess> mongod, ConnectionString url) {
        this.name = name;
        this.kind = kind;
        this.mongod = mongod;
        this.client = MongoClients.create(MongoClientSettings.builder()
                .applyConnectionString(url)
                .uuidRepresentation(UuidRepresentation.STANDARD)
                .build());
        MongoDatabase db = client.getDatabase(DATABASE);
        this.orders = db.getCollection(COLLECTION);
        orders.createIndex(Indexes.ascending("payload.userId", "payload.orderType"));
        orders.createIndex(Indexes.ascending("payload.orderStatus"));
        orders.createIndex(Indexes.ascending("payload.accountInfo.accountId"));
        orders.createIndex(Indexes.ascending("payload.shippingInfo.addressId"));
        String version = db.runCommand(new Document("buildInfo", 1)).getString("version");
        this.where = where + ", MongoDB " + version;
    }

    /** A mongod process on a free local port, started by Flapdoodle. */
    static MongoTarget embedded() {
        TransitionWalker.ReachedState<RunningMongodProcess> mongod = Mongod.instance().start(EMBEDDED_VERSION);
        try {
            ServerAddress a = mongod.current().getServerAddress();
            return new MongoTarget("embedded-mongo", Kind.LOCAL, "mongod started by Flapdoodle on this machine",
                    mongod, new ConnectionString("mongodb://" + a.getHost() + ":" + a.getPort()));
        } catch (RuntimeException e) {
            mongod.close();
            throw e;
        }
    }

    /** A MongoDB reached by a connection string ({@code mongodb+srv://user:password@host/}). */
    static MongoTarget remote(String name, String url) {
        ConnectionString cs = new ConnectionString(url);
        return new MongoTarget(name, Kind.CLOUD, String.join(",", cs.getHosts()), null, cs);
    }

    @Override public String name() { return name; }
    @Override public Kind kind() { return kind; }

    @Override
    public String about() {
        return where + ", one document per order, the payload as a sub-document";
    }

    /** The {@code ping} command: the round trip alone. */
    @Override
    public void ping() {
        client.getDatabase(DATABASE).runCommand(new Document("ping", 1));
    }

    @Override
    public Order create(Order order) {
        if (order.orderId() != null || order.version() != null) {
            throw new IllegalArgumentException("orderId and version must be null when creating a order");
        }
        Instant now = Instant.now();
        UUID id = ids.next(now.toEpochMilli());
        Date at = Date.from(now);
        try {
            orders.insertOne(new Document("_id", id).append("version", 1)
                    .append("createdAt", at).append("lastUpdatedAt", at)
                    .append("payload", payload(order)));
        } catch (MongoWriteException e) {
            if (e.getError().getCategory() == ErrorCategory.DUPLICATE_KEY) {
                throw new IllegalStateException("order " + id + " exists already", e);
            }
            throw e;
        }
        return order.withEnvelope(id, utc(at), utc(at), 1);
    }

    @Override
    public Optional<Order> load(UUID orderId) {
        return Optional.ofNullable(orders.find(Filters.eq("_id", orderId)).first()).map(this::toOrder);
    }

    @Override
    public Order update(Order order) {
        int expected = Math.toIntExact(order.version());
        Date at = new Date();
        long matched = orders.updateOne(
                Filters.and(Filters.eq("_id", order.orderId()), Filters.eq("version", expected)),
                Updates.combine(Updates.set("version", expected + 1), Updates.set("lastUpdatedAt", at),
                        Updates.set("payload", payload(order)))).getMatchedCount();
        if (matched != 1) {
            throw new IllegalStateException("version " + expected + " of " + order.orderId() + " is not the stored one");
        }
        return order.withEnvelope(order.orderId(), order.createdAt(), utc(at), expected + 1);
    }

    @Override
    public boolean delete(UUID orderId) {
        return orders.deleteOne(Filters.eq("_id", orderId)).getDeletedCount() == 1;
    }

    /** As in Postgres: the newest by lastUpdatedAt of the type that is not cancelled. */
    @Override
    public Optional<Order> lookup(String userId, OrderType orderType) {
        return Optional.ofNullable(orders.find(Filters.and(
                        Filters.eq("payload.userId", userId),
                        Filters.eq("payload.orderType", orderType.name()),
                        Filters.ne("payload.orderStatus", OrderStatus.CANCELLED.name())))
                .sort(Sorts.descending("lastUpdatedAt")).limit(1).first()).map(this::toOrder);
    }

    @Override
    public List<Order> byUser(String userId, OrderStatus status) {
        Bson filter = status == null ? Filters.eq("payload.userId", userId)
                : Filters.and(Filters.eq("payload.userId", userId), Filters.eq("payload.orderStatus", status.name()));
        return list(filter);
    }

    @Override
    public List<Order> byAccount(String accountId) {
        return list(Filters.eq("payload.accountInfo.accountId", accountId));
    }

    /** The counterpart of DISTINCT ON: sort by user and time, keep the first of every user. */
    @Override
    public OptionalInt latestOrderPerUser(String userIdPrefix) {
        List<Document> newest = orders.aggregate(List.of(
                Aggregates.match(Filters.regex("payload.userId", "^" + Pattern.quote(userIdPrefix))),
                Aggregates.sort(Sorts.orderBy(Sorts.ascending("payload.userId"), Sorts.descending("lastUpdatedAt"))),
                Aggregates.group("$payload.userId", Accumulators.first("id", "$_id"))
        )).into(new ArrayList<>());
        return OptionalInt.of(newest.size());
    }

    /** Orders of the users with the prefix that an earlier run left behind (it died half-way). */
    int deleteByUserPrefix(String userIdPrefix) {
        return Math.toIntExact(orders.deleteMany(
                Filters.regex("payload.userId", "^" + Pattern.quote(userIdPrefix))).getDeletedCount());
    }

    @Override
    public void close() {
        try {
            client.close();
        } finally {
            if (mongod != null) {
                mongod.close();
            }
        }
    }

    // ---------------------------------------------------------------- mapping

    private List<Order> list(Bson filter) {
        return orders.find(filter).sort(Sorts.descending("_id")).limit(50)
                .map(this::toOrder).into(new ArrayList<>());
    }

    private Document payload(Order order) {
        return Document.parse(json.writeValueAsString(order.payload()));
    }

    private Order toOrder(Document d) {
        Order p = json.readValue(d.get("payload", Document.class).toJson(RELAXED), Order.class);
        return p.withEnvelope(d.get("_id", UUID.class), utc(d.getDate("createdAt")),
                utc(d.getDate("lastUpdatedAt")), d.getInteger("version"));
    }

    private static LocalDateTime utc(Date d) {
        return LocalDateTime.ofInstant(d.toInstant(), ZoneOffset.UTC);
    }
}
