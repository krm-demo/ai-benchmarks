package org.krmdemo.benchmarks.aurora.persistence.jdbc;

import org.krmdemo.benchmarks.aurora.model.Order;
import org.krmdemo.benchmarks.aurora.model.OrderSearchCriteria;
import org.krmdemo.benchmarks.aurora.model.OrderType;
import org.krmdemo.benchmarks.aurora.persistence.OrderNotFoundException;
import org.krmdemo.benchmarks.aurora.persistence.UuidV7Generator;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * All persistence of {@link Order} in an SQL database: the table {@code orders} holds one
 * {@link VersionedEntity} per order, with the order as its JSON payload.
 *
 * <p>{@code orderId}, {@code createdAt}, {@code updatedAt} and {@code version} of an order are
 * the envelope's {@code id}, creation time, {@code lastUpdatedAt} and {@code version}. They are
 * not stored inside the payload; an order gets them from the envelope when it is read.
 */
public class OrderTable {

    public static final String TABLE = "orders";

    private final EntityTable<Order> entities;
    private final SqlDialect dialect;
    // the fields that a search can ask for, as the dialect writes them; MySQL and H2 need a column for each
    private final String userId;
    private final String orderType;
    private final String orderStatus;
    private final String currency;
    private final String accountId;
    private final String addressId;

    public OrderTable(SqlDialect dialect, JdbcClient jdbc, JsonMapper json, Clock clock) {
        this.entities = new EntityTable<>(dialect, jdbc, json, clock, TABLE, Order.class);
        this.dialect = dialect;
        this.userId = dialect.field("user_id", "userId");
        this.orderType = dialect.field("order_type", "orderType");
        this.orderStatus = dialect.field("order_status", "orderStatus");
        this.currency = dialect.field("currency", "currency");
        this.accountId = dialect.field("account_id", "accountInfo", "accountId");
        this.addressId = dialect.field("address_id", "shippingInfo", "addressId");
    }

    public Optional<Order> load(UUID orderId) {
        return entities.findById(orderId).map(OrderTable::toOrder);
    }

    /**
     * Creates the order when {@code version} is null, otherwise updates it.
     *
     * @param reason why it is written; stored as {@code last_updated_reason}
     * @return the stored state, with the generated id, the timestamps and the new version
     * @throws IllegalArgumentException when creating with an orderId, or updating without one
     * @throws OrderNotFoundException when updating an order that does not exist
     * @throws OptimisticLockingFailureException when the stored version differs from the given one
     */
    public Order save(Order order, String reason) {
        return order.version() == null ? insert(order, reason) : update(order, reason);
    }

    /** @return false when there was no such order */
    public boolean delete(UUID orderId) {
        return entities.deleteById(orderId);
    }

    private Order insert(Order order, String reason) {
        if (order.orderId() != null) {
            throw new IllegalArgumentException("orderId is generated; it must be null when creating an order");
        }
        return toOrder(entities.insert(entities.nextId(), order.payload(), reason, copies(order)));
    }

    private Order update(Order order, String reason) {
        if (order.orderId() == null) {
            throw new IllegalArgumentException("orderId is required when version is set");
        }
        try {
            return toOrder(entities.update(order.orderId(), Math.toIntExact(order.version()), order.payload(),
                    reason, copies(order)));
        } catch (OptimisticLockingFailureException e) {
            if (entities.findById(order.orderId()).isEmpty()) {
                throw new OrderNotFoundException(order.orderId());
            }
            throw e;
        }
    }

    private Map<String, String> copies(Order order) {
        return dialect.copiesFields()
                ? Map.of("user_id", order.userId(), "order_type", order.orderType().name(),
                        "order_status", order.orderStatus().name(), "account_id", order.accountInfo().accountId())
                : Map.of();
    }

    /** The most recently updated order of a user of a type that is not cancelled. */
    public Optional<Order> lookup(String userId, OrderType orderType) {
        return entities.find("WHERE " + this.userId + " = :userId AND " + this.orderType + " = :orderType AND "
                                + orderStatus + " <> 'CANCELLED' ORDER BY last_updated_at DESC LIMIT 1",
                        Map.of("userId", userId, "orderType", orderType.name()))
                .stream()
                .findFirst()
                .map(OrderTable::toOrder);
    }

    /** One page of the orders that match all the given criteria, newest first. */
    public List<Order> search(OrderSearchCriteria c) {
        StringBuilder sql = new StringBuilder("WHERE 1 = 1");
        Map<String, Object> p = new HashMap<>();

        if (c.userId() != null) {
            sql.append(" AND " + userId + " = :userId");
            p.put("userId", c.userId());
        }
        if (!c.orderTypes().isEmpty()) {
            sql.append(" AND " + orderType + " IN (:orderTypes)");
            p.put("orderTypes", c.orderTypes().stream().map(Enum::name).toList());
        }
        if (!c.orderStatuses().isEmpty()) {
            sql.append(" AND " + orderStatus + " IN (:orderStatuses)");
            p.put("orderStatuses", c.orderStatuses().stream().map(Enum::name).toList());
        }
        if (c.currency() != null) {
            sql.append(" AND " + currency + " = :currency");
            p.put("currency", c.currency().getCurrencyCode());
        }
        if (c.accountId() != null) {
            sql.append(" AND " + accountId + " = :accountId");
            p.put("accountId", c.accountId());
        }
        if (c.addressId() != null) {
            sql.append(" AND " + addressId + " = :addressId");
            p.put("addressId", c.addressId());
        }
        // the creation time is inside the UUIDv7 id, so a range of creation times is a range of ids
        if (c.createdFrom() != null) {
            sql.append(" AND id >= :createdFromId");
            p.put("createdFromId", dialect.id(firstIdOf(c.createdFrom())));
        }
        if (c.createdTo() != null) {
            sql.append(" AND id < :createdToId");
            p.put("createdToId", dialect.id(firstIdOf(c.createdTo())));
        }
        // for the same reason this is newest first by creation time
        sql.append(" ORDER BY id DESC LIMIT :limit OFFSET :offset");
        p.put("limit", c.limit());
        p.put("offset", c.offset());

        return entities.find(sql.toString(), p).stream().map(OrderTable::toOrder).toList();
    }

    private static UUID firstIdOf(LocalDateTime utc) {
        return UuidV7Generator.firstOf(utc.toInstant(ZoneOffset.UTC).toEpochMilli());
    }

    /** The stored order with the envelope's fields; the timestamps are UTC. */
    public static Order toOrder(VersionedEntity<Order> entity) {
        return entity.payload().withEnvelope(entity.id(),
                LocalDateTime.ofInstant(entity.createdAt(), ZoneOffset.UTC),
                LocalDateTime.ofInstant(entity.lastUpdatedAt(), ZoneOffset.UTC),
                entity.version());
    }
}
