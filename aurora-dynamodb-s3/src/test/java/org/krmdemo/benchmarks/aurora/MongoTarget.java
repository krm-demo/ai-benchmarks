package org.krmdemo.benchmarks.aurora;

import com.mongodb.ConnectionString;
import com.google.auth.oauth2.AccessToken;
import com.google.auth.oauth2.GoogleCredentials;
import com.mongodb.ErrorCategory;
import com.mongodb.MongoClientSettings;
import com.mongodb.MongoCredential;
import com.mongodb.MongoException;
import com.mongodb.MongoWriteException;
import com.mongodb.client.ClientSession;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoDatabase;
import com.mongodb.client.model.Accumulators;
import com.mongodb.client.model.Aggregates;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.mongodb.client.model.Indexes;
import com.mongodb.client.model.Projections;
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

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Supplier;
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
 * Three places: {@link #embedded()} starts a real {@code mongod} next to the test (Flapdoodle; the
 * binary is downloaded once into {@code ~/.embedmongo}, no Docker); {@link #remote} connects by
 * a connection string, for example to MongoDB Atlas; {@link #firestore} is Google's Firestore
 * (Enterprise edition), which speaks the MongoDB protocol. The documents, the queries and the
 * updates are the same everywhere. What is different in Firestore:
 * <ul>
 *   <li>a connection reaches one database, the one in the URL, which exists beforehand;</li>
 *   <li>the indexes exist beforehand too ({@code infra/google/bootstrap.sh}): building one takes
 *       minutes even in an empty database, and the account of the workflow may not create any;</li>
 *   <li>{@link #ping()} is the command {@code hello}: {@code ping} is not among the commands that
 *       Google lists as supported;</li>
 *   <li>a write that meets another one may be refused with the error 112 (contention): nothing was
 *       written, so it is sent again, inside the measured time of the operation. A {@code mongod}
 *       does the same by itself;</li>
 *   <li>the {@code updateOne} of an update is sent in a transaction. Alone it does not refuse a stale
 *       update when several arrive at once: on 2026-12-28 up to 16 of 16 threads were told that they had won,
 *       in 19 rounds of 20, and only one of their changes was stored. {@code findOneAndUpdate} was no better;
 *       in a transaction exactly one won in every round, for 35 ms instead of 22
 *       ({@link FirestoreUpdateRaceTest}).</li>
 * </ul>
 */
final class MongoTarget implements BenchTarget {

    /**
     * The ways to change a document only when it still has the expected version: the version is always
     * in the filter, what differs is who says whether it matched. {@link FirestoreUpdateRaceTest} compares them.
     */
    enum VersionCheck {
        UPDATE_ONE("`updateOne`"),
        FIND_AND_UPDATE("`findOneAndUpdate`"),
        TRANSACTION("`updateOne` in a transaction");

        final String how;

        VersionCheck(String how) {
            this.how = how;
        }
    }

    /** The version of the local mongod; Atlas runs its own (shown in the report). */
    static final Version.Main EMBEDDED_VERSION = Version.Main.V8_0;

    private static final String DATABASE = "aurora_benchmark";
    static final String COLLECTION = "orders";
    /** The fields of every index, in their order; {@code infra/google/bootstrap.sh} creates the same ones. */
    static final List<List<String>> INDEXES = List.of(
            List.of("payload.userId", "payload.orderType"),
            List.of("payload.orderStatus"),
            List.of("payload.accountInfo.accountId"),
            List.of("payload.shippingInfo.addressId"));
    /** Firestore's "Aborted" (WriteConflict in MongoDB): contention, nothing was written. */
    private static final int WRITE_CONFLICT = 112;
    private static final int WRITE_ATTEMPTS = 10;
    private static final JsonWriterSettings RELAXED = JsonWriterSettings.builder().outputMode(JsonMode.RELAXED).build();

    private final String name;
    private final Kind kind;
    private final String where;
    private final TransitionWalker.ReachedState<RunningMongodProcess> mongod;
    private final ConnectionString url;
    private final boolean firestore;
    private final VersionCheck versionCheck;
    private final MongoClient client;
    private final MongoDatabase db;
    private final MongoCollection<Document> orders;
    private final LongAdder conflicts = new LongAdder();
    private final JsonMapper json = JsonMapper.builder().build();
    private final UuidV7Generator ids = new UuidV7Generator();

    private MongoTarget(String name, Kind kind, String where,
                        TransitionWalker.ReachedState<RunningMongodProcess> mongod, ConnectionString url,
                        boolean firestore, MongoCredential credential) {
        this.name = name;
        this.kind = kind;
        this.mongod = mongod;
        this.url = url;
        this.firestore = firestore;
        this.versionCheck = firestore ? VersionCheck.TRANSACTION : VersionCheck.UPDATE_ONE;
        MongoClientSettings.Builder settings = MongoClientSettings.builder()
                .applyConnectionString(url)
                .uuidRepresentation(UuidRepresentation.STANDARD);
        if (credential != null) {
            settings.credential(credential);
        }
        this.client = MongoClients.create(settings.build());
        this.db = client.getDatabase(firestore ? url.getDatabase() : DATABASE);
        this.orders = db.getCollection(COLLECTION);
        if (firestore) {
            System.out.println("[" + name + "] the plan of load by id: " + planOfLoad());
        } else {
            INDEXES.forEach(fields -> orders.createIndex(Indexes.ascending(fields)));
        }
        String version = db.runCommand(new Document("buildInfo", 1)).getString("version");
        this.where = where + (firestore ? ", the protocol of MongoDB " : ", MongoDB ") + version;
    }

    /** A mongod process on a free local port, started by Flapdoodle. */
    static MongoTarget embedded() {
        TransitionWalker.ReachedState<RunningMongodProcess> mongod = Mongod.instance().start(EMBEDDED_VERSION);
        try {
            ServerAddress a = mongod.current().getServerAddress();
            return new MongoTarget("embedded-mongo", Kind.LOCAL, "mongod started by Flapdoodle on this machine",
                    mongod, new ConnectionString("mongodb://" + a.getHost() + ":" + a.getPort()), false, null);
        } catch (RuntimeException e) {
            mongod.close();
            throw e;
        }
    }

    /** A MongoDB reached by a connection string ({@code mongodb+srv://user:password@host/}). */
    static MongoTarget remote(String name, String url) {
        ConnectionString cs = new ConnectionString(url);
        return new MongoTarget(name, Kind.CLOUD, String.join(",", cs.getHosts()), null, cs, false, null);
    }

    /**
     * A Firestore database (Enterprise edition) through its MongoDB API, for example
     * {@code mongodb://UID.LOCATION.firestore.goog:443/DATABASE?loadBalanced=true&tls=true&retryWrites=false}.
     * No password: it signs in with a token of Google's Application Default Credentials (in the
     * workflow the short-lived ones of google-github-actions/auth).
     */
    static MongoTarget firestore(String url) {
        GoogleCredentials google;
        try {
            google = GoogleCredentials.getApplicationDefault()
                    .createScoped("https://www.googleapis.com/auth/cloud-platform");
        } catch (IOException e) {
            throw new UncheckedIOException("no Google credentials to sign in to Firestore with", e);
        }
        return firestore(new ConnectionString(url), MongoCredential.createOidcCredential(null)
                .withMechanismProperty(MongoCredential.OIDC_CALLBACK_KEY, tokenOf(google)));
    }

    /** The way of {@link #firestore(String)} to work, on any MongoDB whose indexes exist: for its test. */
    static MongoTarget firestore(ConnectionString url, MongoCredential credential) {
        if (url.getDatabase() == null) {
            throw new IllegalArgumentException("the URL of Firestore must name its database");
        }
        return new MongoTarget("firestore", Kind.CLOUD,
                "Google Firestore, Enterprise edition, " + String.join(",", url.getHosts()), null, url, true, credential);
    }

    /** The driver asks for a token when it opens connections; a token lives an hour, the library renews it. */
    static MongoCredential.OidcCallback tokenOf(GoogleCredentials google) {
        return context -> {
            try {
                google.refreshIfExpired();
            } catch (IOException e) {
                throw new UncheckedIOException("no access token from Google", e);
            }
            AccessToken token = google.getAccessToken();
            Duration left = Duration.between(Instant.now(), token.getExpirationTime().toInstant());
            return new MongoCredential.OidcCallbackResult(token.getTokenValue(),
                    left.compareTo(Duration.ofSeconds(1)) < 0 ? Duration.ofSeconds(1) : left);
        };
    }

    /** Where it is connected to, with the database when the URL names one. */
    ConnectionString url() {
        return url;
    }

    @Override public String name() { return name; }
    @Override public Kind kind() { return kind; }

    @Override
    public String about() {
        return where + ", one document per order, the payload as a sub-document"
                + (conflicts.sum() == 0 ? "" : "; " + conflicts.sum() + " writes were sent again after the error 112 (contention)");
    }

    /** The {@code ping} command ({@code hello} in Firestore): the round trip alone, no document is read. */
    @Override
    public void ping() {
        db.runCommand(new Document(firestore ? "hello" : "ping", 1));
    }

    @Override
    public Order create(Order order) {
        if (order.orderId() != null || order.version() != null) {
            throw new IllegalArgumentException("orderId and version must be null when creating a order");
        }
        Instant now = Instant.now();
        UUID id = ids.next(now.toEpochMilli());
        Date at = Date.from(now);
        Document row = new Document("_id", id).append("version", 1)
                .append("createdAt", at).append("lastUpdatedAt", at)
                .append("payload", payload(order));
        try {
            write(() -> orders.insertOne(row));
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
        Bson filter = Filters.and(Filters.eq("_id", order.orderId()), Filters.eq("version", expected));
        Bson change = Updates.combine(Updates.set("version", expected + 1), Updates.set("lastUpdatedAt", at),
                Updates.set("payload", payload(order)));
        if (!change(versionCheck, filter, change)) {
            throw new IllegalStateException("version " + expected + " of " + order.orderId() + " is not the stored one");
        }
        return order.withEnvelope(order.orderId(), order.createdAt(), utc(at), expected + 1);
    }

    /** Changes the one document of the filter; false: nothing matched, so the version is another one. */
    boolean change(VersionCheck how, Bson filter, Bson change) {
        return write(() -> switch (how) {
            case UPDATE_ONE -> orders.updateOne(filter, change).getMatchedCount() == 1;
            case FIND_AND_UPDATE -> orders.findOneAndUpdate(filter, change,
                    new FindOneAndUpdateOptions().projection(Projections.include("_id"))) != null;
            case TRANSACTION -> changeInTransaction(filter, change);
        });
    }

    private boolean changeInTransaction(Bson filter, Bson change) {
        try (ClientSession session = client.startSession()) {
            session.startTransaction();
            try {
                boolean matched = orders.updateOne(session, filter, change).getMatchedCount() == 1;
                session.commitTransaction();
                return matched;
            } catch (RuntimeException e) {
                if (session.hasActiveTransaction()) {
                    session.abortTransaction();
                }
                throw e;
            }
        }
    }

    /** For {@link FirestoreUpdateRaceTest}, which looks at what is stored. */
    MongoCollection<Document> orders() {
        return orders;
    }

    @Override
    public boolean delete(UUID orderId) {
        return write(() -> orders.deleteOne(Filters.eq("_id", orderId))).getDeletedCount() == 1;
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
                Aggregates.match(Filters.regex("payload.userId", startsWith(userIdPrefix))),
                Aggregates.sort(Sorts.orderBy(Sorts.ascending("payload.userId"), Sorts.descending("lastUpdatedAt"))),
                Aggregates.group("$payload.userId", Accumulators.first("id", "$_id"))
        )).into(new ArrayList<>());
        return OptionalInt.of(newest.size());
    }

    @Override
    public List<OrderPoller> pollers() {
        return List.of(new OrderPoller.Mongo(orders, this::toOrder, !firestore, WRITE_CONFLICT));
    }

    /** Orders of the users with the prefix that an earlier run left behind (it died half-way). */
    int deleteByUserPrefix(String userIdPrefix) {
        return Math.toIntExact(orders.deleteMany(
                Filters.regex("payload.userId", startsWith(userIdPrefix))).getDeletedCount());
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

    /** Quoted only when it has to be: every MongoDB finds the range of an index from a plain prefix. */
    private static String startsWith(String prefix) {
        return "^" + (prefix.matches("[A-Za-z0-9-]+") ? prefix : Pattern.quote(prefix));
    }

    /**
     * One write; in Firestore sent again when it was refused because of contention, after a short
     * random pause that doubles. An update that lost the race then finds another version, as anywhere.
     */
    private <T> T write(Supplier<T> operation) {
        for (int attempt = 1; ; attempt++) {
            try {
                return operation.get();
            } catch (MongoException e) {
                if (!firestore || e.getCode() != WRITE_CONFLICT || attempt == WRITE_ATTEMPTS) {
                    throw e;
                }
                conflicts.increment();
                try {
                    Thread.sleep(ThreadLocalRandom.current().nextLong(5, 10L << Math.min(attempt, 7)));
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw e;
                }
            }
        }
    }

    /**
     * How Firestore finds a document by its {@code _id}: it makes no index on {@code _id} by itself,
     * and a scan of the table for every order would be slow and dear. For the log, never a failure.
     */
    private String planOfLoad() {
        try {
            return db.runCommand(new Document("explain",
                    new Document("find", COLLECTION).append("filter", new Document("_id", ids.next(0))))
                    .append("verbosity", "queryPlanner")).toJson(RELAXED);
        } catch (MongoException e) {
            return "not available (" + e.getMessage() + ")";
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
