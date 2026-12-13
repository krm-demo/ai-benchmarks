package org.krmdemo.benchmarks.aurora.model;

/**
 * The customer account that placed an order.
 *
 * @param accountId   account id
 * @param accountName display name of the account
 */
public record AccountInfo(
        String accountId,
        String accountName) {
}
