package com.aleksandarparipovic.marel_app.production_order.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/**
 * "Zamenska varijanta za ostatak": the original line keeps
 * {@code keepQuantity} pieces of its ordered variant, and the remainder moves
 * to a NEW line in {@code productVariantId}, linked back for the audit trail.
 *
 * <p>How many of the original will really be delivered is the caller's number:
 * work logs carry no variant, so no computation can know it better than the
 * person closing the shortfall.
 */
public record LineItemSubstitutionRequest(
        /** Pieces of the ORIGINAL variant that stay on the original line. */
        @NotNull @Min(1) Integer keepQuantity,
        /** The substitute variant the remainder moves to. */
        @NotNull Long productVariantId,
        /** Why, in the performer's words. Optional. */
        String note
) {
}
