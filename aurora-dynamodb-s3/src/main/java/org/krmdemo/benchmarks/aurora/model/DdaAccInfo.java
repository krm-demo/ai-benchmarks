package org.krmdemo.benchmarks.aurora.model;

/**
 * The demand deposit account (DDA) that funds an order.
 *
 * @param ddaAccNum account number
 * @param ddaBankId the bank that holds it
 */
public record DdaAccInfo(
        String ddaAccNum,
        String ddaBankId) {
}
