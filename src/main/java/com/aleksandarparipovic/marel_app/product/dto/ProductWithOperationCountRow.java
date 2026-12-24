package com.aleksandarparipovic.marel_app.product.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
@AllArgsConstructor
public class ProductWithOperationCountRow {

    private Long productId;
    // What the viewer's role calls the product, when it keeps its own name; the
    // projection writes the standard name and the service swaps it in place.
    // The grid never edits the name (renaming lives on the detail page), so the
    // raw name is not carried alongside.
    @lombok.Setter
    private String productName;
    private String productCode;
    private String description;
    // Serialized as `isActive`: that is the name the products table reads and
    // filters by. The constructor (JPA projection) keeps its positional order.
    @JsonProperty("isActive")
    private Boolean active;
    private Long operationCount;

    // Catalogue fields the list shows: the catalogue number that identifies the
    // article, the subtype the product name is qualified by, and the type/family
    // it is filed under. All null for an uncategorised product. The constructor
    // (JPA projection) keeps these in positional order after operationCount.
    private String catalogNumber;
    private String subtype;
    private String productTypeName;
    private String familyName;
    // An INTERNI proizvod — the grid shows a badge, the board a filter.
    private Boolean virtual;
    // V113 — first half of the "Kod", and the shared group label as stored
    // (null = the product stands under its own name).
    private String baseCode;
    private String productGroup;
}
