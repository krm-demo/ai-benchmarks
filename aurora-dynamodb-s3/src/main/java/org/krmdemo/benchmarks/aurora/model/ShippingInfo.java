package org.krmdemo.benchmarks.aurora.model;

/**
 * Where an order is shipped.
 *
 * @param addressId   id of the delivery address
 * @param countryCode ISO 3166 country code of the address
 */
public record ShippingInfo(
        String addressId,
        String countryCode) {
}
