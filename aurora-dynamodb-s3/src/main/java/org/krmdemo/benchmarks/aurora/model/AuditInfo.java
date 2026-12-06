package org.krmdemo.benchmarks.aurora.model;

import java.time.Instant;

/**
 * Who saved an order, when, and on which build.
 *
 * @param userAgent   {@code User-Agent} of the caller; {@code null} when it did not come over HTTP
 * @param timestamp   when the save was handled (UTC)
 * @param runtimeInfo the process that handled it
 */
public record AuditInfo(
        String userAgent,
        Instant timestamp,
        RuntimeInfo runtimeInfo) {
}
