package com.aleksandarparipovic.marel_app.production_order.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDate;

/**
 * One line added to an EXISTING order without resending the whole form — the
 * "Dodaj u ovaj nalog" action on work recorded outside the order's razrada.
 *
 * <p>Deliberately not the whole-order PUT: that save replaces every line with a
 * fresh row, which detaches the razrada already submitted against the old ids.
 * This touches nothing but the one line it adds.
 */
public record LineItemAddRequest(
        @NotNull Long productId,
        /** Required when the product has live variants, as on the order form. */
        Long productVariantId,
        /** V88: which identity of the product is ordered; NULL = the main product itself. */
        Long productSubstituteId,
        @NotNull @Min(1) Integer quantity,
        LocalDate deliveryDeadline,
        String description,
        String note,
        /**
         * When set, no new line is made: this EXISTING line of the same product
         * and variant grows by {@code quantity} instead. The caller chooses —
         * the screen knows whether a matching line is already on the order.
         */
        Long mergeIntoLineItemId
) {
}
