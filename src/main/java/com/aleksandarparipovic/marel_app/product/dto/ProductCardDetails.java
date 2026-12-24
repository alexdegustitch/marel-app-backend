package com.aleksandarparipovic.marel_app.product.dto;

import java.util.List;

/**
 * What the catalogue card shows beyond the list row itself: where the product
 * is filed (ids, so the type and family names can be links), its photo, how
 * many orders are open on it, its other identities and what it varies by.
 *
 * @param productTypeId    null for an uncategorised product
 * @param productTypeCode  the code the product's own "Kod" starts with — the product's
 *                         base code since V113, under the name older screens read
 * @param familyId         null for an uncategorised product
 * @param imageFileId      the starred photo, else the first one; null = no photo
 * @param typeImageFileId  the type's photo, for a card whose product has none of
 *                         its own; shown labelled, never as the product's
 * @param activeOrderCount live production orders still in CREATED — the same
 *                         meaning of "active" the customer board uses
 * @param substitutes      the substitute products that can be ordered today
 * @param variantAttributes WHICH attributes tell its variants apart (the type's live
 *                         ones) — names only, the values are on the product's page
 */
public record ProductCardDetails(
        Long productTypeId,
        String productTypeCode,
        Long familyId,
        Long imageFileId,
        Long typeImageFileId,
        long activeOrderCount,
        List<Substitute> substitutes,
        List<VariantAttributeName> variantAttributes
) {

    public record Substitute(Long id, String name, String code, String catalogNumber) {
    }

    public record VariantAttributeName(Long id, String name) {
    }
}
