package org.krmdemo.benchmarks.aurora.model;

import java.time.LocalDateTime;
import java.util.Currency;
import java.util.Set;

/**
 * Filters of {@code OrderJdbcClient.search}. Every field is optional; the given ones are
 * combined with AND. Results are ordered by creation time, newest first.
 *
 * @param createdFrom created at or after (inclusive, UTC)
 * @param createdTo   created before (exclusive, UTC)
 * @param limit       page size; 50 by default, at most 500
 * @param offset      rows to skip; 0 by default
 */
public record OrderSearchCriteria(
        String userId,
        Set<OrderType> orderTypes,
        Set<OrderStatus> orderStatuses,
        Currency currency,
        String ddaAccNum,
        String invAccNum,
        LocalDateTime createdFrom,
        LocalDateTime createdTo,
        Integer limit,
        Integer offset) {

    public static final int DEFAULT_LIMIT = 50;
    public static final int MAX_LIMIT = 500;

    public OrderSearchCriteria {
        orderTypes = orderTypes == null ? Set.of() : Set.copyOf(orderTypes);
        orderStatuses = orderStatuses == null ? Set.of() : Set.copyOf(orderStatuses);
        limit = (limit == null || limit < 1) ? DEFAULT_LIMIT : Math.min(limit, MAX_LIMIT);
        offset = (offset == null || offset < 0) ? 0 : offset;
    }

    public static OrderSearchCriteria ofUser(String userId, OrderStatus status) {
        return new OrderSearchCriteria(userId, null, status == null ? null : Set.of(status),
                null, null, null, null, null, null, null);
    }

    public static OrderSearchCriteria ofDdaAccount(String ddaAccNum) {
        return new OrderSearchCriteria(null, null, null, null, ddaAccNum, null, null, null, null, null);
    }
}
