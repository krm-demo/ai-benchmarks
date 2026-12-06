package org.krmdemo.benchmarks.aurora.model;

import java.time.LocalDateTime;
import java.util.Currency;
import java.util.UUID;

/**
 * The business object of the benchmark: a standing order of a user, funded from one account
 * and paid into another, of about 0.5 KB as JSON.
 *
 * <p>A {@code null} {@code version} means a new order: it is inserted, and its {@code orderId}
 * (which must be {@code null}) is generated. A non-null version is an update that succeeds only
 * when it equals the stored one (optimistic locking).
 *
 * <p>{@code orderId}, {@code createdAt}, {@code updatedAt} and {@code version} are the envelope
 * of the stored row or item, not a part of the stored payload.
 *
 * @param orderId       a time-ordered UUIDv7, generated on create
 * @param orderType     kind of order
 * @param orderStatus   lifecycle state
 * @param userId        owner of the order
 * @param ddaAccInfo    the account it is funded from
 * @param invAccInfo    the account it pays into
 * @param currency      ISO 4217 currency
 * @param thresholdInfo limits; optional
 * @param auditInfo     who saved it, when, and on which build; optional
 * @param createdAt     set on create (UTC)
 * @param updatedAt     set on every save (UTC)
 * @param version       1 after the insert, plus 1 on every update
 */
public record Order(
        UUID orderId,
        OrderType orderType,
        OrderStatus orderStatus,
        String userId,
        DdaAccInfo ddaAccInfo,
        InvAccInfo invAccInfo,
        Currency currency,
        ThresholdsInfo thresholdInfo,
        AuditInfo auditInfo,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        Long version) {

    /** The same order without its envelope fields: what is stored as the payload. */
    public Order payload() {
        return new Order(null, orderType, orderStatus, userId, ddaAccInfo, invAccInfo, currency,
                thresholdInfo, auditInfo, null, null, null);
    }

    /** The same order with the envelope fields of the stored row or item. */
    public Order withEnvelope(UUID id, LocalDateTime created, LocalDateTime updated, long version) {
        return new Order(id, orderType, orderStatus, userId, ddaAccInfo, invAccInfo, currency,
                thresholdInfo, auditInfo, created, updated, version);
    }

    /** The same order in another status (the update of the benchmark). */
    public Order withStatus(OrderStatus status) {
        return new Order(orderId, orderType, status, userId, ddaAccInfo, invAccInfo, currency,
                thresholdInfo, auditInfo, createdAt, updatedAt, version);
    }
}
