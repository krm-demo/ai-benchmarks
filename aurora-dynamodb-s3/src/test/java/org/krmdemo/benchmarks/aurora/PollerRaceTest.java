package org.krmdemo.benchmarks.aurora;

import com.mongodb.ConnectionString;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.krmdemo.benchmarks.aurora.model.Order;
import software.amazon.awssdk.auth.credentials.AnonymousCredentialsProvider;
import software.amazon.awssdk.core.checksums.RequestChecksumCalculation;
import software.amazon.awssdk.core.checksums.ResponseChecksumValidation;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The race of the pollers where the benchmark itself does not run it in the build: the pollers of S3
 * against a small stand-in for S3, those of Firestore on the embedded {@code mongod}; and that the
 * judge of the race notices what it is there for. (Spanner: {@link SpannerEmulatorTest}.)
 */
class PollerRaceTest {

    private static final int POLLERS = 16;

    /** Fills the target and empties it again with its best way. */
    static PollerRace.Result race(BenchTarget db, int orders, int pollers) throws Exception {
        Set<UUID> table = new HashSet<>();
        for (int i = 0; i < orders; i++) {
            table.add(db.create(FirestoreModeTest.order("poll-u" + i / 10)).orderId());
        }
        Set<UUID> alive = ConcurrentHashMap.newKeySet();
        alive.addAll(table);
        PollerRace.Result result = PollerRace.run(db.pollers().get(0), pollers, table, alive);
        assertTrue(result.ok(), result.toString());
        assertFalse(result.stopped(), result.toString());
        assertEquals(orders, result.taken(), result.toString());
        assertEquals(0, result.strangers(), result.toString());
        assertTrue(alive.isEmpty());
        for (UUID id : table) {
            assertTrue(db.load(id).isEmpty(), "still there: " + id);
        }
        return result;
    }

    @Test
    void firestoreOnTheEmbeddedMongo() throws Exception {
        try (MongoTarget mongod = MongoTarget.embedded();
             MongoTarget db = MongoTarget.firestore(
                     new ConnectionString(mongod.url().getConnectionString() + "/aurora-benchmark"), null)) {
            race(db, 500, POLLERS);
        }
    }

    @Test
    void s3OnAStandIn() throws Exception {
        try (FakeS3 fake = new FakeS3(); S3Target db = new S3Target(fake.client(), "bucket", false)) {
            PollerRace.Result result = race(db, 500, POLLERS);
            // every poller goes through all pages for its own share
            assertTrue(result.looks() >= POLLERS * (450 / FakeS3.PAGE), result.toString());
        }
    }

    @Test
    void anOrderThatNobodyGetsIsNoticed() throws Exception {
        try (H2Target db = new H2Target(4)) {
            UUID there = db.create(FirestoreModeTest.order("poll-u1")).orderId();
            UUID lost = UUID.randomUUID();
            PollerRace.Result result = PollerRace.run(db.pollers().get(0), 4, Set.of(there, lost), new HashSet<>(),
                    Duration.ofMillis(500));
            assertEquals(1, result.missing());
            assertFalse(result.ok());
        }
    }

    @Test
    void anOrderHandedOutTwiceIsNoticed() {
        PollerRace.Ledger ledger = new PollerRace.Ledger(Set.of(ID), new HashSet<>());
        List<Order> order = List.of(FirestoreModeTest.order("u").withEnvelope(ID, null, null, 1));
        assertEquals(1, ledger.take(order));
        assertEquals(0, ledger.take(order));
        assertEquals(1, ledger.twice());
    }

    private static final UUID ID = UUID.randomUUID();

    /**
     * As much of S3 as the target uses, over HTTP, in memory: conditional PUT, GET, HEAD, conditional DELETE,
     * LIST by pages. It follows what the S3 documentation says; whether S3 does too, only a real run can tell.
     */
    private static final class FakeS3 implements AutoCloseable {

        static final int PAGE = 100;

        private record Stored(byte[] body, String etag, Map<String, String> meta) {}

        private final ConcurrentSkipListMap<String, Stored> objects = new ConcurrentSkipListMap<>();
        private final HttpServer server;
        private final ExecutorService threads = Executors.newCachedThreadPool();

        FakeS3() throws IOException {
            System.setProperty("sun.net.httpserver.nodelay", "true");      // else 40 ms for every answer
            server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            server.setExecutor(threads);
            server.createContext("/bucket", this::handle);
            server.start();
        }

        S3Client client() {
            return S3Client.builder().region(Region.US_EAST_1).credentialsProvider(AnonymousCredentialsProvider.create())
                    .endpointOverride(URI.create("http://" + server.getAddress().getHostString() + ":" + server.getAddress().getPort()))
                    .forcePathStyle(true).httpClient(Pools.http(POLLERS))
                    .requestChecksumCalculation(RequestChecksumCalculation.WHEN_REQUIRED)
                    .responseChecksumValidation(ResponseChecksumValidation.WHEN_REQUIRED)
                    .serviceConfiguration(c -> c.chunkedEncodingEnabled(false))
                    .build();
        }

        private void handle(HttpExchange x) throws IOException {
            try (x) {
                byte[] body = x.getRequestBody().readAllBytes();
                String key = x.getRequestURI().getPath().replaceFirst("^/bucket/?", "");
                String ifMatch = x.getRequestHeaders().getFirst("If-Match");
                switch (x.getRequestMethod()) {
                    case "PUT" -> put(x, key, body, ifMatch);
                    case "DELETE" -> {
                        boolean[] deleted = {ifMatch == null};
                        boolean[] there = {ifMatch == null};
                        objects.computeIfPresent(key, (k, old) -> {
                            there[0] = true;
                            deleted[0] |= old.etag.equals(ifMatch);
                            return deleted[0] ? null : old;
                        });
                        answer(x, deleted[0] ? 204 : there[0] ? 412 : 404, null);
                    }
                    default -> {
                        if (key.isEmpty()) {
                            answer(x, 200, list(x.getRequestURI().getRawQuery()).getBytes(StandardCharsets.UTF_8));
                            return;
                        }
                        Stored o = objects.get(key);
                        if (o == null) {
                            answer(x, 404, "<Error><Code>NoSuchKey</Code></Error>".getBytes(StandardCharsets.UTF_8));
                            return;
                        }
                        x.getResponseHeaders().set("ETag", o.etag);
                        o.meta.forEach((name, value) -> x.getResponseHeaders().set(name, value));
                        answer(x, 200, o.body);
                    }
                }
            }
        }

        private void put(HttpExchange x, String key, byte[] body, String ifMatch) throws IOException {
            Map<String, String> meta = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
            x.getRequestHeaders().forEach((name, values) -> {
                if (name.toLowerCase().startsWith("x-amz-meta-")) {
                    meta.put(name, values.get(0));
                }
            });
            Stored stored = new Stored(body, "\"" + UUID.nameUUIDFromBytes(body) + "\"", meta);
            boolean create = x.getRequestHeaders().getFirst("If-None-Match") != null;
            boolean[] written = {false};
            objects.compute(key, (k, old) -> {
                written[0] = create ? old == null : ifMatch == null || old != null && old.etag.equals(ifMatch);
                return written[0] ? stored : old;
            });
            x.getResponseHeaders().set("ETag", stored.etag);
            answer(x, written[0] ? 200 : 412, null);
        }

        private String list(String query) {
            String from = "";
            for (String p : query.split("&")) {
                if (p.startsWith("continuation-token=")) {
                    from = URLDecoder.decode(p.substring("continuation-token=".length()), StandardCharsets.UTF_8);
                }
            }
            List<String> keys = objects.tailMap(from, false).keySet().stream().limit(PAGE + 1).toList();
            boolean more = keys.size() > PAGE;
            StringBuilder xml = new StringBuilder("<ListBucketResult><IsTruncated>" + more + "</IsTruncated>");
            if (more) {
                xml.append("<NextContinuationToken>").append(keys.get(PAGE - 1)).append("</NextContinuationToken>");
            }
            keys.stream().limit(PAGE).forEach(k -> xml.append("<Contents><Key>").append(k).append("</Key></Contents>"));
            return xml.append("</ListBucketResult>").toString();
        }

        private static void answer(HttpExchange x, int status, byte[] body) throws IOException {
            boolean none = body == null || x.getRequestMethod().equals("HEAD");
            x.sendResponseHeaders(status, none ? -1 : body.length);
            if (!none) {
                x.getResponseBody().write(body);
            }
        }

        @Override
        public void close() {
            server.stop(0);
            threads.shutdownNow();
        }
    }
}
