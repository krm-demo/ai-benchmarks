package org.krmdemo.benchmarks.aurora.persistence;

/** Thrown when an order that must exist cannot be found. */
public class OrderNotFoundException extends RuntimeException {

    public OrderNotFoundException(Object orderId) {
        super("Order not found: " + orderId);
    }
}
