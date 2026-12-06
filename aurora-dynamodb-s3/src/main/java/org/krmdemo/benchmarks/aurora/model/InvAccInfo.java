package org.krmdemo.benchmarks.aurora.model;

/**
 * The investment account that an order pays into.
 *
 * @param invAccNum account number
 * @param occdCode  OCCD code of the account
 */
public record InvAccInfo(
        String invAccNum,
        String occdCode) {
}
