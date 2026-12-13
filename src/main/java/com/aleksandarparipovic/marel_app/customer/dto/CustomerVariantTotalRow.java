package com.aleksandarparipovic.marel_app.customer.dto;

import java.time.LocalDate;

/**
 * One variant's share of a product's total for one customer — the unfolded row
 * under {@link CustomerProductTotalRow}.
 *
 * @param productVariantId  null for the lines that named no variant; the page
 *                          prints those as "bez varijante"
 * @param variantLabel      the variant as pickers print it; null when
 *                          {@code productVariantId} is null
 * @param variantAttributes the attribute pairs, when the variant has them
 */
public record CustomerVariantTotalRow(
        Long productVariantId,
        String variantLabel,
        String variantAttributes,
        long totalQuantity,
        long orderCount,
        LocalDate lastOrderDate
) {
}
