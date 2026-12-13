package com.aleksandarparipovic.marel_app.customer.dto;

import java.time.LocalDate;

/**
 * One product in "everything this customer has ordered": total pieces across
 * their live production orders, how many orders named it, how many distinct
 * variants those lines used, and when it was last ordered. Summed at read
 * time, like {@link CustomerTopProductRow} — never a stored counter.
 *
 * @param variantCount distinct variants on the counted lines; 0 means every
 *                     line was the bare product, so there is nothing to unfold
 */
public record CustomerProductTotalRow(
        Long productId,
        String productName,
        String productCode,
        String catalogNumber,
        long totalQuantity,
        long orderCount,
        long variantCount,
        LocalDate lastOrderDate
) {
}
