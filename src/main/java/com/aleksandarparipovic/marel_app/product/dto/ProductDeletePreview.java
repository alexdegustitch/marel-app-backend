package com.aleksandarparipovic.marel_app.product.dto;

import java.util.List;

/**
 * What stands in the way of deleting one product, and what would go with it,
 * said before the dialog asks anything.
 *
 * @param deletable    true when {@code blockers} is empty
 * @param blockers     one sentence per place the product (or one of its
 *                     operations) is used, in Serbian, ready to print
 * @param operations   how many operations — archived included — go with it
 * @param operationTemplates how many template operations go with it
 * @param normVersions how many recorded norms of those operations go with it
 * @param variants     how many variants go with it
 * @param variantAttributes how many attributes those variants are built from go with it
 * @param substitutes  how many substitute codes go with it
 * @param images       how many images (the product's and its variants') go with it
 * @param customerFavourites how many customers' usual lines ("uobičajene stavke") name it and go with it
 */
public record ProductDeletePreview(
        boolean deletable,
        List<String> blockers,
        long operations,
        long operationTemplates,
        long normVersions,
        long variants,
        long variantAttributes,
        long substitutes,
        long images,
        long customerFavourites
) {
}
