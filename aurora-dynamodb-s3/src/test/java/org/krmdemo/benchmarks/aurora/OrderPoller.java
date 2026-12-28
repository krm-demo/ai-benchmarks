package org.krmdemo.benchmarks.aurora;

import com.google.cloud.spanner.DatabaseClient;
import com.google.cloud.spanner.ResultSet;
import com.google.cloud.spanner.Statement;
import com.google.cloud.spanner.StructReader;
import com.mongodb.MongoException;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.FindOneAndDeleteOptions;
import com.mongodb.client.model.Sorts;
import org.bson.Document;
import org.krmdemo.benchmarks.aurora.model.Order;
import org.krmdemo.benchmarks.aurora.persistence.jdbc.OrderJdbcClient;
import org.krmdemo.benchmarks.aurora.persistence.jdbc.VersionedEntityJdbcClient;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import software.amazon.awssdk.core.ResponseBytes;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.ConditionalCheckFailedException;
import software.amazon.awssdk.services.dynamodb.model.ReturnValue;
import software.amazon.awssdk.services.dynamodb.model.ScanRequest;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.model.S3Object;
import tools.jackson.databind.json.JsonMapper;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.BiFunction;
import java.util.function.Function;

/**
 * How a storage hands out its orders to many pollers at once: one record per way, all of them here,
 * side by side. {@link PollerRace} runs them and does not know which one it has.
 *
 * <p>To <b>take</b> an order is to delete it and get it back, in one atomic step of the storage: of all
 * pollers that want an order exactly one gets it. (A queue that must survive the death of a worker would
 * mark the order with a lease and delete it later; that is a second write of the same kind.)
 *
 * <p>Two families:
 * <ul>
 *   <li>the storage itself steers the pollers apart: {@link Postgres}, {@link SqlTransaction} (H2,
 *       MySQL), {@link Mongo}. A poller asks for the oldest orders, whichever they are;</li>
 *   <li>the storage can only refuse: {@link DynamoDb}, {@link S3}, {@link Spanner}. A poller
 *       {@linkplain LookThenTake looks for candidates and then tries to take them}.</li>
 * </ul>
 */
sealed interface OrderPoller {

    /** The way in a few words, for the report. */
    String how();

    /** Poller number {@code me} of {@code all}, with what it needs of the pool until it is closed. */
    Session open(int me, int all) throws Exception;

    /** One poller at work; used by one thread. */
    interface Session extends AutoCloseable {

        /**
         * Takes what the storage gives in one go, {@code batch} orders at most. Nothing: at this moment there
         * is no order that this poller could take.
         */
        List<Order> poll(int batch, Tally tally) throws Exception;

        @Override
        default void close() throws Exception {
        }
    }

    /** What the polls of one poller cost beyond the orders that it took. */
    final class Tally {
        /** Requests that only looked for candidates. */
        long looks;
        /** Attempts to take an order (or a batch, where it is all or nothing) that another poller was faster at. */
        long lost;
    }

    /** What an SQL poller does about the rows that another one has locked. */
    enum Locking {
        SKIP_LOCKED("FOR UPDATE SKIP LOCKED"),
        /** Waits for them, to find out that they are gone: what {@code SKIP LOCKED} is worth. */
        WAIT("FOR UPDATE");

        final String sql;

        Locking(String sql) {
            this.sql = sql;
        }
    }

    // ---------------------------------------------------------------- the storage steers the pollers apart

    /** Postgres: lock, delete and return in one statement, one round trip for the whole batch. */
    record Postgres(DataSource pool, JsonMapper json, Locking locking) implements OrderPoller {

        @Override
        public String how() {
            return "`" + locking.sql + "` + `DELETE … RETURNING`, one statement";
        }

        @Override
        public Session open(int me, int all) throws SQLException {
            Connection connection = pool.getConnection();
            JdbcClient jdbc = JdbcClient.create(new SingleConnectionDataSource(connection, true));
            var entities = new VersionedEntityJdbcClient<>(jdbc, json, Clock.systemUTC(), OrderJdbcClient.TABLE, Order.class);
            // a CTE with FOR UPDATE is never merged into the DELETE, so LIMIT is counted once
            String sql = "WITH next AS (SELECT id AS next_id FROM orders ORDER BY id LIMIT :batch " + locking.sql + ")"
                    + " DELETE FROM orders USING next WHERE id = next_id"
                    + " RETURNING " + VersionedEntityJdbcClient.COLUMNS;
            return new Session() {
                @Override
                public List<Order> poll(int batch, Tally tally) {
                    try {
                        return jdbc.sql(sql).param("batch", batch).query(entities::mapRow).list().stream()
                                .map(OrderJdbcClient::toOrder).toList();
                    } catch (TransientDataAccessException lockedTooLong) {
                        tally.lost++;
                        return List.of();
                    }
                }

                @Override
                public void close() throws SQLException {
                    connection.close();
                }
            };
        }
    }

    /**
     * MySQL and H2 have no {@code DELETE … RETURNING}: a transaction of three round trips, the locking
     * {@code SELECT}, the {@code DELETE} and the commit. The rows stay locked for two of them.
     *
     * @param columns what {@code rows} reads
     * @param key     an order's id as the value of the column {@code id}
     */
    record SqlTransaction(DataSource pool, String columns, RowMapper<Order> rows, Function<UUID, Object> key,
                          Locking locking) implements OrderPoller {

        @Override
        public String how() {
            return "`" + locking.sql + "`, `DELETE`, commit";
        }

        @Override
        public Session open(int me, int all) throws SQLException {
            Connection connection = pool.getConnection();
            // READ COMMITTED: MySQL's default would lock the gaps between the rows as well
            connection.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
            connection.setAutoCommit(false);
            JdbcClient jdbc = JdbcClient.create(new SingleConnectionDataSource(connection, true));
            String select = "SELECT " + columns + " FROM orders ORDER BY id LIMIT :batch " + locking.sql;
            return new Session() {
                @Override
                public List<Order> poll(int batch, Tally tally) throws SQLException {
                    try {
                        List<Order> next = jdbc.sql(select).param("batch", batch).query(rows).list();
                        if (!next.isEmpty()) {
                            jdbc.sql("DELETE FROM orders WHERE id IN (:ids)")
                                    .param("ids", next.stream().map(o -> key.apply(o.orderId())).toList()).update();
                        }
                        connection.commit();
                        return next;
                    } catch (TransientDataAccessException lockedTooLong) {
                        connection.rollback();
                        tally.lost++;
                        return List.of();
                    }
                }

                @Override
                public void close() throws SQLException {
                    connection.rollback();
                    connection.close();      // the pool puts autocommit and the isolation back
                }
            };
        }
    }

    /**
     * MongoDB and Firestore: {@code findOneAndDelete}, one order per round trip, there is no such call for
     * several. Two pollers that meet at the same document are sorted out inside the server, which looks
     * for the next one; Firestore may refuse instead (the error 112, nothing was deleted).
     *
     * @param oldestFirst sorted by {@code _id}; not in Firestore, which has no index on it by itself
     *                    and would read the whole table for every order
     */
    record Mongo(MongoCollection<Document> orders, Function<Document, Order> toOrder, boolean oldestFirst,
                 int writeConflict) implements OrderPoller {

        @Override
        public String how() {
            return "`findOneAndDelete`, one order at a time";
        }

        @Override
        public Session open(int me, int all) {
            FindOneAndDeleteOptions options = new FindOneAndDeleteOptions();
            if (oldestFirst) {
                options.sort(Sorts.ascending("_id"));
            }
            return (batch, tally) -> {
                try {
                    Document taken = orders.findOneAndDelete(new Document(), options);
                    return taken == null ? List.of() : List.of(toOrder.apply(taken));
                } catch (MongoException e) {
                    if (e.getCode() != writeConflict) {
                        throw e;
                    }
                    tally.lost++;
                    Thread.sleep(ThreadLocalRandom.current().nextLong(5, 50));
                    return List.of();
                }
            };
        }
    }

    // ---------------------------------------------------------------- the storage can only refuse

    /**
     * Looks for candidates without locking anything, then takes them with a delete that tells whether the
     * order was still there. If all pollers looked at the same place they would mostly refuse each other,
     * so a poller begins with its own share of the table; when that is empty it helps with what is left
     * of the others, in random order. Every order is open to every poller all the time.
     *
     * @param <C> a candidate
     * @param <P> where the next page of candidates begins
     */
    abstract class LookThenTake<C, P> implements Session {

        /** @param next where to go on; {@code null}: this was the last page */
        record Page<C, P>(List<C> found, P next) {}

        /** After so many losses in a row the candidates are out of date: better to look again. */
        private static final int OUT_OF_DATE = 3;

        private final int atOnce;
        private final Deque<C> seen = new ArrayDeque<>();
        private boolean ownShare = true;
        private int lostInARow;
        private P next;

        /** @param atOnce how many candidates one {@link #take} can have at most */
        LookThenTake(int atOnce) {
            this.atOnce = atOnce;
        }

        /** One page of this poller's own share, or of the whole table; from the start when {@code from} is null. */
        abstract Page<C, P> look(boolean ownShare, P from);

        /** Takes those of the candidates that are still there. */
        abstract List<Order> take(List<C> candidates);

        @Override
        public final List<Order> poll(int batch, Tally tally) {
            while (true) {
                if (seen.isEmpty()) {
                    boolean own = ownShare;
                    tally.looks++;
                    Page<C, P> page = look(own, next);
                    next = page.next();
                    ownShare = own && next != null;
                    if (page.found().isEmpty()) {
                        if (!own && next == null) {
                            return List.of();
                        }
                        continue;
                    }
                    List<C> found = new ArrayList<>(page.found());
                    if (!own) {
                        Collections.shuffle(found, ThreadLocalRandom.current());
                    }
                    seen.addAll(found);
                }
                List<C> candidates = new ArrayList<>();
                while (candidates.size() < Math.min(batch, atOnce) && !seen.isEmpty()) {
                    candidates.add(seen.poll());
                }
                List<Order> taken = take(candidates);
                tally.lost += candidates.size() - taken.size();
                if (!taken.isEmpty()) {
                    lostInARow = 0;
                    return taken;
                }
                if (++lostInARow >= OUT_OF_DATE && !ownShare) {
                    lostInARow = 0;
                    seen.clear();
                    next = null;
                }
            }
        }
    }

    /**
     * DynamoDB: a {@code Scan} finds the keys, its own segment first (the parallel scan of DynamoDB). Then a
     * {@code DeleteItem} on the condition that the item exists, which returns it. One round trip and one order
     * each; the order of time is not kept, the keys are spread by their hash.
     *
     * <p>The condition is not for show: a plain delete that returns the old item says as much, but in DynamoDB
     * Local two of them at the same moment both got the item. The race found it (2026-12-28).
     */
    record DynamoDb(DynamoDbClient ddb, String table, Function<Map<String, AttributeValue>, Order> toOrder)
            implements OrderPoller {

        @Override
        public String how() {
            return "`Scan` of its own segment, conditional `DeleteItem`";
        }

        @Override
        public Session open(int me, int all) {
            return new LookThenTake<Map<String, AttributeValue>, Map<String, AttributeValue>>(1) {
                @Override
                Page<Map<String, AttributeValue>, Map<String, AttributeValue>> look(boolean ownShare,
                                                                                    Map<String, AttributeValue> from) {
                    ScanRequest.Builder scan = ScanRequest.builder().tableName(table).consistentRead(true)
                            .projectionExpression("id").exclusiveStartKey(from);
                    if (ownShare) {
                        scan.segment(me).totalSegments(all);
                    }
                    var page = ddb.scan(scan.build());
                    return new Page<>(page.items(), page.hasLastEvaluatedKey() ? page.lastEvaluatedKey() : null);
                }

                @Override
                List<Order> take(List<Map<String, AttributeValue>> candidates) {
                    try {
                        return List.of(toOrder.apply(ddb.deleteItem(b -> b.tableName(table).key(candidates.get(0))
                                .conditionExpression("attribute_exists(id)")
                                .returnValues(ReturnValue.ALL_OLD)).attributes()));
                    } catch (ConditionalCheckFailedException gone) {
                        return List.of();
                    }
                }
            };
        }
    }

    /**
     * S3: a {@code LIST} finds the keys, a thousand at a time; the poller's own share are the keys with its
     * remainder of the hash. Then {@code GET} and {@code DELETE} with {@code If-Match}, two round
     * trips for one order: a plain {@code DELETE} answers the same whether the object was there or not.
     *
     * @param prefix  of the keys, with the slash at its end
     * @param toOrder the order from its key and its object
     */
    record S3(S3Client s3, String bucket, String prefix,
              BiFunction<String, ResponseBytes<GetObjectResponse>, Order> toOrder) implements OrderPoller {

        @Override
        public String how() {
            return "`LIST`, `GET`, `DELETE` with `If-Match`";
        }

        @Override
        public Session open(int me, int all) {
            return new LookThenTake<String, String>(1) {
                @Override
                Page<String, String> look(boolean ownShare, String from) {
                    var page = s3.listObjectsV2(b -> b.bucket(bucket).prefix(prefix).continuationToken(from));
                    List<String> keys = page.contents().stream().map(S3Object::key)
                            .filter(key -> !ownShare || Math.floorMod(key.hashCode(), all) == me).toList();
                    return new Page<>(keys, Boolean.TRUE.equals(page.isTruncated()) ? page.nextContinuationToken() : null);
                }

                @Override
                List<Order> take(List<String> candidates) {
                    String key = candidates.get(0);
                    try {
                        ResponseBytes<GetObjectResponse> object = s3.getObjectAsBytes(b -> b.bucket(bucket).key(key));
                        s3.deleteObject(b -> b.bucket(bucket).key(key).ifMatch(object.response().eTag()));
                        return List.of(toOrder.apply(key, object));
                    } catch (S3Exception e) {
                        // 404: gone; 412: gone or changed; 409: another delete of it was under way
                        if (e.statusCode() == 404 || e.statusCode() == 412 || e.statusCode() == 409) {
                            return List.of();
                        }
                        throw e;
                    }
                }
            };
        }
    }

    /**
     * Spanner has {@code FOR UPDATE} but no {@code SKIP LOCKED}: pollers that ask for the oldest orders would
     * stand in one line. So a read without locks finds the ids, its own share first (by the remainder of a hash),
     * and {@code DELETE … THEN RETURN} takes a batch of them: the statement and the commit, two round trips.
     */
    record Spanner(DatabaseClient db, List<String> columns, Function<StructReader, Order> toOrder)
            implements OrderPoller {

        private static final int PAGE = 1_000;

        @Override
        public String how() {
            return "a read of its own share of ids, `DELETE … THEN RETURN`, commit";
        }

        @Override
        public Session open(int me, int all) {
            return new LookThenTake<String, String>(Integer.MAX_VALUE) {
                @Override
                Page<String, String> look(boolean ownShare, String from) {
                    Statement.Builder query = Statement.newBuilder("SELECT id FROM orders WHERE id > @from"
                                    + (ownShare ? " AND ABS(MOD(FARM_FINGERPRINT(id), @all)) = @me" : "")
                                    + " ORDER BY id LIMIT " + PAGE)
                            .bind("from").to(from == null ? "" : from);
                    if (ownShare) {
                        query.bind("all").to((long) all).bind("me").to((long) me);
                    }
                    List<String> ids = new ArrayList<>();
                    try (ResultSet rs = db.singleUse().executeQuery(query.build())) {
                        while (rs.next()) {
                            ids.add(rs.getString(0));
                        }
                    }
                    return new Page<>(ids, ids.size() == PAGE ? ids.get(PAGE - 1) : null);
                }

                @Override
                List<Order> take(List<String> candidates) {
                    Statement delete = Statement.newBuilder("DELETE FROM orders WHERE id IN UNNEST(@ids) THEN RETURN "
                            + String.join(", ", columns)).bind("ids").toStringArray(candidates).build();
                    return db.readWriteTransaction().run(tx -> {
                        List<Order> taken = new ArrayList<>();
                        try (ResultSet rs = tx.executeQuery(delete)) {
                            while (rs.next()) {
                                taken.add(toOrder.apply(rs));
                            }
                        }
                        return taken;
                    });
                }
            };
        }
    }
}
