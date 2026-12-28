package org.krmdemo.benchmarks.aurora;

import org.krmdemo.benchmarks.aurora.model.Order;
import org.krmdemo.benchmarks.aurora.model.OrderStatus;
import org.krmdemo.benchmarks.aurora.model.OrderType;
import org.krmdemo.benchmarks.aurora.persistence.UuidV7Generator;
import software.amazon.awssdk.core.ResponseBytes;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.S3Exception;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * S3 as a key-value store: one object per order, {@code orders/<id>.json}, the bucket of
 * {@code infra/aurora-benchmark.yaml}.
 * <ul>
 *   <li>the body is {@code {"version": n, "order": {…}}}: the order as JSON (without its system
 *       fields) <b>and its version</b>. The version must be inside the body: the ETag of S3
 *       Standard is the MD5 of the body, so an update that writes the same order again (an ABA:
 *       ACTIVE → ACTIVE) would keep the ETag, and a second update from the old ETag would win
 *       too. Found by the race of the benchmark, when the version was only metadata;</li>
 *   <li>{@code version}, {@code createdAt} and {@code lastUpdatedAt} are also user metadata
 *       ({@code x-amz-meta-*}), so a HEAD shows them without the body;</li>
 *   <li>create is a conditional PUT ({@code If-None-Match: *}): it fails when the key exists;</li>
 *   <li>update is a conditional PUT ({@code If-Match: <ETag>}): S3 refuses it (412) when the
 *       object changed since that ETag, which is the optimistic lock. Like an HTTP client, the
 *       target remembers the ETag of every version it wrote or read; when the caller's version is
 *       not the remembered one, it asks S3 first (HEAD), one more round trip;</li>
 *   <li>delete is one DELETE. S3 answers 204 whether the key was there or not, so it reports
 *       {@code true} without knowing (a HEAD first would double the round trips).</li>
 * </ul>
 * No search: S3 has no indexes on what is inside the objects. The ways there (a LIST of a prefix
 * and a GET of each object, extra "index" objects per user, S3 Tables or Athena) are other
 * designs, not the same query, so the report shows "—" for the searches.
 */
final class S3Target implements BenchTarget {

    private static final String PREFIX = "orders/";
    private static final String SUFFIX = ".json";
    private static final String PING_KEY = PREFIX + "ping-no-such-key" + SUFFIX;

    private final S3Client s3;
    private final String bucket;
    private final boolean express;
    private final JsonMapper json = JsonMapper.builder().build();
    private final UuidV7Generator ids = new UuidV7Generator();
    /** order id → the version and the ETag that this client last wrote or read. */
    private final Map<UUID, Tag> etags = new ConcurrentHashMap<>();

    private record Tag(long version, String etag) {}

    S3Target(S3Client s3, String bucket, boolean express) {
        this.s3 = s3;
        this.bucket = bucket;
        this.express = express;
    }

    /** The real S3: credentials and region from the environment, the bucket from infra/aurora-benchmark.yaml. */
    static S3Target aws(String bucket, int connections) {
        return new S3Target(S3Client.builder().httpClient(Pools.http(connections)).build(), bucket, false);
    }

    /**
     * S3 Express One Zone: a directory bucket ({@code <name>--<az-id>--x-s3}) in one availability
     * zone. The same API and the same code; the SDK sees the bucket name, goes to the zonal
     * endpoint and signs with a session ({@code CreateSession}) by itself.
     */
    static S3Target express(String bucket, int connections) {
        return new S3Target(S3Client.builder().httpClient(Pools.http(connections)).build(), bucket, true);
    }

    @Override public String name() { return express ? "s3-express" : "s3"; }
    @Override public Kind kind() { return Kind.CLOUD; }

    @Override
    public String about() {
        return "bucket " + bucket + " in " + s3.serviceClientConfiguration().region()
                + (express ? " (S3 Express One Zone, one availability zone)" : " (S3 Standard)")
                + ", one JSON object per order; no search";
    }

    @Override
    public boolean searches() {
        return false;
    }

    /** HEAD of a key that does not exist: 404, the round trip alone. */
    @Override
    public void ping() {
        try {
            s3.headObject(b -> b.bucket(bucket).key(PING_KEY));
        } catch (NoSuchKeyException e) {
            // expected
        } catch (S3Exception e) {
            if (e.statusCode() != 404) {
                throw e;
            }
        }
    }

    @Override
    public Order create(Order order) {
        if (order.orderId() != null || order.version() != null) {
            throw new IllegalArgumentException("orderId and version must be null when creating a order");
        }
        Instant now = Instant.now();
        UUID id = ids.next(now.toEpochMilli());
        String etag = s3.putObject(b -> b.bucket(bucket).key(key(id)).contentType("application/json")
                        .ifNoneMatch("*").metadata(meta(1, now, now)),
                RequestBody.fromString(body(order, 1))).eTag();
        etags.put(id, new Tag(1, etag));
        return withSystemFields(order, id, now, now, 1);
    }

    @Override
    public Optional<Order> load(UUID orderId) {
        ResponseBytes<GetObjectResponse> r;
        try {
            r = s3.getObjectAsBytes(b -> b.bucket(bucket).key(key(orderId)));
        } catch (NoSuchKeyException e) {
            return Optional.empty();
        }
        Order order = toOrder(orderId, r);
        etags.put(orderId, new Tag(order.version(), r.response().eTag()));
        return Optional.of(order);
    }

    @Override
    public Order update(Order order) {
        UUID id = order.orderId();
        long expected = order.version();
        Tag known = etags.get(id);
        if (known == null || known.version() != expected) {
            HeadObjectResponse head = s3.headObject(b -> b.bucket(bucket).key(key(id)));
            known = new Tag(Long.parseLong(head.metadata().get("version")), head.eTag());
            if (known.version() != expected) {
                throw new IllegalStateException("version " + expected + " of " + id + " is not the stored one");
            }
        }
        String ifMatch = known.etag();
        Instant created = order.createdAt().toInstant(ZoneOffset.UTC);
        Instant now = Instant.now();
        long next = expected + 1;
        String etag;
        try {
            etag = s3.putObject(b -> b.bucket(bucket).key(key(id)).contentType("application/json")
                            .ifMatch(ifMatch).metadata(meta(next, created, now)),
                    RequestBody.fromString(body(order, next))).eTag();
        } catch (S3Exception e) {
            // 412: the ETag changed; 409: another conditional write to the key was under way
            if (e.statusCode() == 412 || e.statusCode() == 409) {
                etags.remove(id);
                throw new IllegalStateException("version " + expected + " of " + id + " is not the stored one", e);
            }
            throw e;
        }
        etags.put(id, new Tag(next, etag));
        return withSystemFields(order, id, created, now, next);
    }

    @Override
    public boolean delete(UUID orderId) {
        s3.deleteObject(b -> b.bucket(bucket).key(key(orderId)));
        etags.remove(orderId);
        return true;
    }

    @Override
    public Optional<Order> lookup(String userId, OrderType orderType) {
        throw new UnsupportedOperationException("S3 has no search");
    }

    @Override
    public List<Order> byUser(String userId, OrderStatus status) {
        throw new UnsupportedOperationException("S3 has no search");
    }

    @Override
    public List<Order> byAccount(String accountId) {
        throw new UnsupportedOperationException("S3 has no search");
    }

    @Override
    public List<OrderPoller> pollers() {
        return List.of(new OrderPoller.S3(s3, bucket, PREFIX, (key, object) ->
                toOrder(UUID.fromString(key.substring(PREFIX.length(), key.length() - SUFFIX.length())), object)));
    }

    @Override
    public void close() {
        s3.close();
    }

    // ---------------------------------------------------------------- mapping

    private static String key(UUID id) {
        return PREFIX + id + SUFFIX;
    }

    private static Map<String, String> meta(long version, Instant created, Instant updated) {
        return Map.of("version", Long.toString(version),
                "created-at", created.toString(),
                "last-updated-at", updated.toString());
    }

    /** What is stored: the version inside the body, so that every update changes the ETag. */
    private record Body(long version, Order order) {}

    private String body(Order p, long version) {
        return json.writeValueAsString(new Body(version, p.payload()));
    }

    private Order toOrder(UUID id, ResponseBytes<GetObjectResponse> object) {
        Map<String, String> m = object.response().metadata();
        return withSystemFields(json.readValue(object.asUtf8String(), Body.class).order(), id,
                Instant.parse(m.get("created-at")), Instant.parse(m.get("last-updated-at")),
                Long.parseLong(m.get("version")));
    }

    private static Order withSystemFields(Order p, UUID id, Instant created, Instant updated,
                                                     long version) {
        return new Order(id, p.orderType(), p.orderStatus(), p.userId(), p.accountInfo(), p.shippingInfo(),
                p.currency(), p.limitsInfo(), p.auditInfo(),
                LocalDateTime.ofInstant(created, ZoneOffset.UTC),
                LocalDateTime.ofInstant(updated, ZoneOffset.UTC),
                version);
    }
}
