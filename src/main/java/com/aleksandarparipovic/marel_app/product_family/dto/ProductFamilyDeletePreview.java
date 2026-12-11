package com.aleksandarparipovic.marel_app.product_family.dto;

import java.util.List;

/**
 * What stands in the way of deleting a family, and what would go with it.
 *
 * @param deletable        true when {@code blockers} is empty
 * @param blockers         one sentence per reason, ready to print
 * @param types            its types, archived included
 * @param products         their products, archived included
 * @param archivedProducts how many of those products are archived
 */
public record ProductFamilyDeletePreview(
        boolean deletable,
        List<String> blockers,
        long types,
        long products,
        long archivedProducts
) {
}
