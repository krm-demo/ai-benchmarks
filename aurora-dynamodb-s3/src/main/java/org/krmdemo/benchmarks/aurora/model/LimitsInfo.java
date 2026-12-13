package org.krmdemo.benchmarks.aurora.model;

import java.math.BigDecimal;

/**
 * Limits of an order. All values are optional; when both bounds of a pair are present, the
 * minimum must not exceed the maximum.
 */
public record LimitsInfo(
        BigDecimal quantityMin,
        BigDecimal quantityMax,
        BigDecimal priceMin,
        BigDecimal priceMax) {

    public LimitsInfo {
        requireOrdered("quantity", quantityMin, quantityMax);
        requireOrdered("price", priceMin, priceMax);
    }

    private static void requireOrdered(String name, BigDecimal min, BigDecimal max) {
        if (min != null && max != null && min.compareTo(max) > 0) {
            throw new IllegalArgumentException(name + "Min must not exceed " + name + "Max");
        }
    }
}
