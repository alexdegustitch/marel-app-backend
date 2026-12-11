package com.aleksandarparipovic.marel_app.product_type.dto;

import java.util.List;

/**
 * What stands in the way of deleting a type, and what would go with it.
 *
 * @param deletable          true when {@code blockers} is empty
 * @param blockers           one sentence per reason, ready to print
 * @param products           its products, archived included — they go with it, and
 *                           only when the caller says so explicitly
 * @param archivedProducts   how many of those are archived (the page does not list them)
 * @param templateOperations operations in its template
 * @param variantAttributes  its variant attributes
 * @param specAttributes     its specification columns
 */
public record ProductTypeDeletePreview(
        boolean deletable,
        List<String> blockers,
        long products,
        long archivedProducts,
        long templateOperations,
        long variantAttributes,
        long specAttributes
) {
}
