package org.krmdemo.benchmarks.aurora;

import org.krmdemo.benchmarks.aurora.model.Order;
import org.krmdemo.benchmarks.aurora.model.OrderStatus;
import org.krmdemo.benchmarks.aurora.model.OrderType;
import org.krmdemo.benchmarks.aurora.persistence.UuidV7Generator;
import software.amazon.awssdk.enhanced.dynamodb.document.EnhancedDocument;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeDefinition;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.BillingMode;
import software.amazon.awssdk.services.dynamodb.model.GlobalSecondaryIndex;
import software.amazon.awssdk.services.dynamodb.model.KeySchemaElement;
import software.amazon.awssdk.services.dynamodb.model.KeyType;
import software.amazon.awssdk.services.dynamodb.model.ProjectionType;
import software.amazon.awssdk.services.dynamodb.model.ScalarAttributeType;
import software.amazon.dynamodb.services.local.embedded.DynamoDBEmbedded;
import software.amazon.dynamodb.services.local.shared.access.AmazonDynamoDBLocal;
import software.amazon.awssdk.services.dynamodb.model.ConditionalCheckFailedException;
import software.amazon.awssdk.services.dynamodb.model.ReturnValue;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * DynamoDB, with the table and indexes of {@code infra/aurora-benchmark.yaml}:
 * <ul>
 *   <li>key {@code id} (the UUIDv7 as text, so it sorts by creation time);</li>
 *   <li>index {@code byUser}: {@code userId} + {@code id};</li>
 *   <li>index {@code byAccount}: {@code accountId} + {@code id}.</li>
 * </ul>
 * The order is stored as a native DynamoDB map ({@code payload}), not as a string, so it is
 * JSON that the database understands, like JSONB. The attributes that the indexes and
 * conditions need are copied next to it.
 */
final class DynamoDbTarget implements BenchTarget {

    private final String name;
    private final String about;
    private final DynamoDbClient ddb;
    private final AmazonDynamoDBLocal local;
    private final String table;
    private final JsonMapper json = JsonMapper.builder().build();
    private final UuidV7Generator ids = new UuidV7Generator();

    private DynamoDbTarget(String name, String about, DynamoDbClient ddb, AmazonDynamoDBLocal local, String table) {
        this.name = name;
        this.about = about;
        this.ddb = ddb;
        this.local = local;
        this.table = table;
    }

    /** The real DynamoDB: credentials and region from the environment, the table from infra/aurora-benchmark.yaml. */
    static DynamoDbTarget aws(String table, int connections) {
        DynamoDbClient ddb = DynamoDbClient.builder().httpClient(Pools.http(connections)).build();
        return new DynamoDbTarget("dynamodb", "table " + table + " in " + ddb.serviceClientConfiguration().region()
                + ", on demand", ddb, null, table);
    }

    /**
     * DynamoDB Local in this JVM, in memory (SQLite inside), no Docker and no network: what Zonky
     * is for Postgres. The table and its indexes are created here as in infra/aurora-benchmark.yaml.
     */
    static DynamoDbTarget embedded() {
        AmazonDynamoDBLocal local = DynamoDBEmbedded.create();
        DynamoDbClient ddb = local.dynamoDbClient();
        String table = "aurora-benchmark";
        ddb.createTable(b -> b.tableName(table)
                .billingMode(BillingMode.PAY_PER_REQUEST)
                .attributeDefinitions(attr("id"), attr("userId"), attr("accountId"))
                .keySchema(key("id", KeyType.HASH))
                .globalSecondaryIndexes(index("byUser", "userId"), index("byAccount", "accountId")));
        return new DynamoDbTarget("embedded-dynamodb", "DynamoDB Local (in-process, in memory) on the runner",
                ddb, local, table);
    }

    private static AttributeDefinition attr(String name) {
        return AttributeDefinition.builder().attributeName(name).attributeType(ScalarAttributeType.S).build();
    }

    private static KeySchemaElement key(String name, KeyType type) {
        return KeySchemaElement.builder().attributeName(name).keyType(type).build();
    }

    private static GlobalSecondaryIndex index(String name, String hashKey) {
        return GlobalSecondaryIndex.builder().indexName(name)
                .keySchema(key(hashKey, KeyType.HASH), key("id", KeyType.RANGE))
                .projection(p -> p.projectionType(ProjectionType.ALL))
                .build();
    }

    @Override public String name() { return name; }
    @Override public Kind kind() { return local != null ? Kind.LOCAL : Kind.CLOUD; }

    @Override public String about() { return about; }

    /** DynamoDB has no "SELECT 1": a strongly consistent read of a key that does not exist. */
    @Override
    public void ping() {
        ddb.getItem(b -> b.tableName(table).key(PING_KEY).consistentRead(true));
    }

    private static final Map<String, AttributeValue> PING_KEY = Map.of("id", AttributeValue.fromS("ping"));

    @Override
    public Order create(Order order) {
        if (order.orderId() != null || order.version() != null) {
            throw new IllegalArgumentException("orderId and version must be null when creating a order");
        }
        Instant now = Instant.now();
        UUID id = ids.next(now.toEpochMilli());
        Map<String, AttributeValue> item = item(order, id, now, now, 1);
        ddb.putItem(b -> b.tableName(table).item(item).conditionExpression("attribute_not_exists(id)"));
        return toOrder(item);
    }

    @Override
    public Optional<Order> load(UUID orderId) {
        var r = ddb.getItem(b -> b.tableName(table).key(key(orderId)));
        return r.hasItem() && !r.item().isEmpty() ? Optional.of(toOrder(r.item())) : Optional.empty();
    }

    @Override
    public Order update(Order order) {
        int expected = Math.toIntExact(order.version());
        Instant created = order.createdAt().toInstant(ZoneOffset.UTC);
        Map<String, AttributeValue> item = item(order, order.orderId(), created, Instant.now(), expected + 1);
        try {
            ddb.putItem(b -> b.tableName(table).item(item)
                    .conditionExpression("version = :expected")
                    .expressionAttributeValues(Map.of(":expected", n(expected))));
        } catch (ConditionalCheckFailedException e) {
            throw new IllegalStateException("version " + expected + " of " + order.orderId() + " is not the stored one", e);
        }
        return toOrder(item);
    }

    @Override
    public boolean delete(UUID orderId) {
        var r = ddb.deleteItem(b -> b.tableName(table).key(key(orderId)).returnValues(ReturnValue.ALL_OLD));
        return r.hasAttributes() && !r.attributes().isEmpty();
    }

    /** A user has a handful of orders: one query on byUser, then pick in memory. */
    @Override
    public Optional<Order> lookup(String userId, OrderType orderType) {
        return byUser(userId, null).stream()
                .filter(p -> p.orderType() == orderType && p.orderStatus() != OrderStatus.CANCELLED)
                .max(Comparator.comparing(Order::updatedAt));
    }

    @Override
    public List<Order> byUser(String userId, OrderStatus status) {
        Map<String, AttributeValue> values = new HashMap<>(Map.of(":u", s(userId)));
        String filter = null;
        if (status != null) {
            filter = "orderStatus = :s";
            values.put(":s", s(status.name()));
        }
        String f = filter;
        return ddb.query(b -> b.tableName(table).indexName("byUser")
                        .keyConditionExpression("userId = :u")
                        .filterExpression(f)
                        .expressionAttributeValues(values)
                        .scanIndexForward(false)
                        .limit(50))
                .items().stream().map(this::toOrder).toList();
    }

    @Override
    public List<Order> byAccount(String accountId) {
        return ddb.query(b -> b.tableName(table).indexName("byAccount")
                        .keyConditionExpression("accountId = :d")
                        .expressionAttributeValues(Map.of(":d", s(accountId)))
                        .scanIndexForward(false)
                        .limit(50))
                .items().stream().map(this::toOrder).toList();
    }

    @Override
    public List<OrderPoller> pollers() {
        return List.of(new OrderPoller.DynamoDb(ddb, table, this::toOrder));
    }

    @Override
    public void close() {
        ddb.close();
        if (local != null) {
            local.shutdown();
        }
    }

    // ---------------------------------------------------------------- mapping

    private Map<String, AttributeValue> item(Order p, UUID id, Instant created, Instant updated, int version) {
        Order payload = p.payload();
        Map<String, AttributeValue> item = new HashMap<>();
        item.put("id", s(id.toString()));
        item.put("version", n(version));
        item.put("createdAt", s(created.toString()));
        item.put("lastUpdatedAt", s(updated.toString()));
        item.put("userId", s(p.userId()));
        item.put("orderType", s(p.orderType().name()));
        item.put("orderStatus", s(p.orderStatus().name()));
        item.put("accountId", s(p.accountInfo().accountId()));
        item.put("payload", AttributeValue.fromM(EnhancedDocument.fromJson(json.writeValueAsString(payload)).toMap()));
        return item;
    }

    private Order toOrder(Map<String, AttributeValue> item) {
        String payloadJson = EnhancedDocument.fromAttributeValueMap(item.get("payload").m()).toJson();
        Order p = json.readValue(payloadJson, Order.class);
        return new Order(UUID.fromString(item.get("id").s()),
                p.orderType(), p.orderStatus(), p.userId(), p.accountInfo(), p.shippingInfo(),
                p.currency(), p.limitsInfo(), p.auditInfo(),
                LocalDateTime.ofInstant(Instant.parse(item.get("createdAt").s()), ZoneOffset.UTC),
                LocalDateTime.ofInstant(Instant.parse(item.get("lastUpdatedAt").s()), ZoneOffset.UTC),
                Long.parseLong(item.get("version").n()));
    }

    private static Map<String, AttributeValue> key(UUID id) {
        return Map.of("id", s(id.toString()));
    }

    private static AttributeValue s(String v) {
        return AttributeValue.fromS(v);
    }

    private static AttributeValue n(long v) {
        return AttributeValue.fromN(Long.toString(v));
    }
}
