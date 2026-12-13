package com.aleksandarparipovic.marel_app.production_order.dto;

import java.util.List;

public record ProductionOrderLineItemDto(
        Long id,
        Long productId,
        String productName,
        /**
         * The product's own code and catalogue number, so the page can print
         * the identity next to the name — when the line names a substitute,
         * the substitute's pair below is the one actually ordered.
         */
        String productCode,
        String productCatalogNumber,
        /** The ordered variant (V78); both null on a product without variants. */
        Long productVariantId,
        String productVariantLabel,
        /**
         * The same variant spelled out attribute by attribute
         * ("Šraf: Al · Navrtka: Prohrom"), for screens that print it after the
         * product name. Null on a product without variants, and on a variant
         * that carries no values.
         */
        String productVariantAttributes,
        /** V88: the ordered identity — all four null on a line ordered as the main product. */
        Long productSubstituteId,
        String productSubstituteName,
        String productSubstituteCode,
        String productSubstituteCatalogNumber,
        String productDescription,
        Integer lineOrder,
        String note,
        /** V82: the customer accepts another variant on this line when the ordered one falls short. */
        Boolean substitutionAllowed,
        /** V82: set on a line a substitution created — the line whose remainder it carries. */
        Long substitutedFromLineItemId,
        /**
         * What the replaced line ordered, spelled for a badge: its variant's
         * attributes, or its label, or the product name. Null on a line no
         * substitution created.
         */
        String substitutedFromLabel,
        java.time.OffsetDateTime substitutedAt,
        String substitutedByName,
        String substitutionNote,
        List<ProductionOrderLineItemQuantityDto> quantities,
        List<ProductionOrderLineItemNoteDto> notes
) {
}
