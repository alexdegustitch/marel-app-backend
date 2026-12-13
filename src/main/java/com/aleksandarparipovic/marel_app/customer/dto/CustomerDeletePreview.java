package com.aleksandarparipovic.marel_app.customer.dto;

import java.util.List;

/**
 * What stands in the way of deleting one customer, said before the dialog asks
 * anything — the {@code ProductDeletePreview} pattern.
 *
 * @param deletable        true when {@code blockers} is empty
 * @param blockers         one sentence per reason, in Serbian, ready to print
 * @param frequentVariants how many frequent-variant rows go with the customer
 */
public record CustomerDeletePreview(
        boolean deletable,
        List<String> blockers,
        long frequentVariants
) {
}
