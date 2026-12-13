package com.aleksandarparipovic.marel_app.operation.dto;

/**
 * How many ORDERS the operation's product is on — distinct orders, not lines:
 * a product on three lines of one order is one order. Active = production
 * orders not yet delivered or cancelled, sample orders not closed or cancelled.
 */
public record OperationOrderCountsDto(
        long activeProduction,
        long allProduction,
        long activeSamples,
        long allSamples
) {
}
