package com.aleksandarparipovic.marel_app.operation.dto;

import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;

@Data
@NoArgsConstructor
public class OperationWithProductNameDto {
    private Long id;
    private String operationName;
    /**
     * The operation's own (viewer-independent) name. operationName above carries
     * the viewer's display name; the rename title MUST prefill from this field.
     * Filled by the service after the projection runs.
     */
    private String standardName;
    private Integer minNorm;
    private Integer maxNorm;
    private Boolean normRequired;
    private LocalDate normDate;
    private Integer unitsPerProduct;
    private Long productId;
    private String productName;
    /** The product's subtype, carried so the service can compose the standard shown name. */
    private String productSubtype;
    /**
     * What the product's own page titles itself for this viewer: the role's
     * display name when one is kept, else productName [+ " " + subtype].
     * Filled by the service, not the projection (V86 dropped the global override).
     */
    private String productDisplayName;
    /** The product's catalogue number ("kataloški broj"); null when it carries none. */
    private String catalogNumber;
    private Long workCodeCategoryId;
    // The norm in force was entered without a date on purpose ("privremena").
    // Lets the edit form show the box already ticked.
    private Boolean normTemporary;
    /** An OSNOVNA operation — no product, no norm; the page hides both. */
    private Boolean standalone;

    /*
     * The V77 binding — the variant values this operation exists for. Filled
     * AFTER the projection rather than inside it: the table takes one row per
     * attribute, so a join in the constructor query could return the operation
     * more than once and turn a detail page into a NonUniqueResult. The service
     * reads the entity's rows and sets these.
     *
     * Empty list and null singles = the operation applies to every variant of
     * its product, which is what every pre-V77 operation means.
     */
    /** e.g. "Navrtka" — the FIRST bound attribute, for pre-multi clients. */
    private String bindingAttributeName;
    /** e.g. "Cu" — the value of that attribute. */
    private String bindingOptionValue;
    /** The whole binding — one row per attribute, AND across rows. */
    private java.util.List<OperationBindingDto> bindings;

    /** Null = live. The page opens either way; archived draws the banner. */
    private java.time.OffsetDateTime archivedAt;
    /** Why it was archived — printed on the banner. */
    private String archivedReason;

    /**
     * The projection constructor. Written out instead of {@code @AllArgsConstructor}
     * so the binding fields above can be added without rewriting the JPQL that
     * builds this DTO ({@code OperationRepository.findByIdWithProduct}).
     */
    public OperationWithProductNameDto(
            Long id,
            String operationName,
            Integer minNorm,
            Integer maxNorm,
            Boolean normRequired,
            LocalDate normDate,
            Integer unitsPerProduct,
            Long productId,
            String productName,
            String productSubtype,
            String catalogNumber,
            Long workCodeCategoryId,
            Boolean normTemporary,
            Boolean standalone,
            java.time.OffsetDateTime archivedAt,
            String archivedReason
    ) {
        this.id = id;
        this.operationName = operationName;
        this.minNorm = minNorm;
        this.maxNorm = maxNorm;
        this.normRequired = normRequired;
        this.normDate = normDate;
        this.unitsPerProduct = unitsPerProduct;
        this.productId = productId;
        this.productName = productName;
        this.productSubtype = productSubtype;
        this.catalogNumber = catalogNumber;
        this.workCodeCategoryId = workCodeCategoryId;
        this.normTemporary = normTemporary;
        this.standalone = standalone;
        this.archivedAt = archivedAt;
        this.archivedReason = archivedReason;
    }
}
