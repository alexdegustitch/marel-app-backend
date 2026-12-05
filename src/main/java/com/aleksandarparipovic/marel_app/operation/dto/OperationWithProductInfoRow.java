package com.aleksandarparipovic.marel_app.operation.dto;

import lombok.Getter;

import java.time.LocalDate;

@Getter
public class OperationWithProductInfoRow {

    private final Long operationId;
    private final Long productId;
    // The names the VIEWER sees — the role's own display names when kept. Set
    // after the projection runs; the projection itself writes the standard ones.
    @lombok.Setter
    private String operationName;
    @lombok.Setter
    private String productName;
    // The product's subtype — raw material for the shown name (name + subtype),
    // composed in the service the way the product's own page composes it.
    private final String productSubtype;
    /**
     * The operation's own (viewer-independent) name, for the rename/edit forms:
     * operationName above may be a display name, and writing that back as the
     * real name would rename the operation for everybody. Not part of the
     * projection constructor; the service fills it.
     */
    @lombok.Setter
    private String standardName;
    private final Integer minNorm;
    private final Integer maxNorm;
   //  private final boolean normRequired;
    private final Integer unitsPerProduct;
    private final LocalDate normDate;
    private final Long workCodeCategoryId;
    private final Long operationCount;
    // The product's catalogue number — shown on the product band and searchable
    // alongside the product and operation names.
    private final String catalogNumber;
    // The norm in force was entered without a date on purpose ("privremena").
    // When true, normDate is null and the grid reads "Privremena" in its place.
    private final boolean normTemporary;
    // An OSNOVNA operation — no product; the grid shows a badge where the
    // product band would be.
    private final boolean standalone;
    // The operation's own description. Carried so the add-operations drawer can
    // hand a copy the source's whole definition, not only its name.
    private final String description;

    /**
     * The projection constructor — written out (standardName excluded) so the
     * Criteria query that builds this row keeps its 15 columns.
     */
    public OperationWithProductInfoRow(
            Long operationId,
            Long productId,
            String operationName,
            String productName,
            String productSubtype,
            Integer minNorm,
            Integer maxNorm,
            Integer unitsPerProduct,
            LocalDate normDate,
            Long workCodeCategoryId,
            Long operationCount,
            String catalogNumber,
            boolean normTemporary,
            boolean standalone,
            String description
    ) {
        this.operationId = operationId;
        this.productId = productId;
        this.operationName = operationName;
        this.productName = productName;
        this.productSubtype = productSubtype;
        this.minNorm = minNorm;
        this.maxNorm = maxNorm;
        this.unitsPerProduct = unitsPerProduct;
        this.normDate = normDate;
        this.workCodeCategoryId = workCodeCategoryId;
        this.operationCount = operationCount;
        this.catalogNumber = catalogNumber;
        this.normTemporary = normTemporary;
        this.standalone = standalone;
        this.description = description;
    }
}
