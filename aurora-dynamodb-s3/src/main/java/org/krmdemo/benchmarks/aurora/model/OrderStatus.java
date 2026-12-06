package org.krmdemo.benchmarks.aurora.model;

/** Lifecycle state of an order. CANCELLED is terminal. */
public enum OrderStatus {
    ACTIVE,
    PAUSED,
    CANCELLED
}
