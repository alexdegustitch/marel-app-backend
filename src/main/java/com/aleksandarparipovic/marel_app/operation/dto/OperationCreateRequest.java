package com.aleksandarparipovic.marel_app.operation.dto;


import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.time.LocalDate;

@Data
public class OperationCreateRequest {

    /** Required for a product operation; must be absent for a standalone one. */
    private Long productId;

    /**
     * TRUE creates an OSNOVNA (standalone) operation: no product, no norm
     * fields, category required. The service refuses mixtures out loud.
     */
    private Boolean standalone;

    @NotBlank
    private String operationName;

    /** Optional free text. A copy made from an existing operation sends the
     * source's description, so the copy is the whole definition, not the name alone. */
    private String description;

    private LocalDate normDate;

    private Integer minNorm;

    private Integer maxNorm;

    private Boolean normRequired;

    // The norm is entered without a date on purpose ("privremena"). Only
    // meaningful when a norm value is present; excludes normDate.
    private Boolean temporary;

    private Integer unitsPerProduct;

    private Long workCodeCategoryId;

    /**
     * V77 — the binding: the attribute value this operation exists for, when
     * the AddOperationsDrawer picked one. Null = applies to every variant.
     * Only for product operations; refused on standalone ones.
     */
    private Long variantAttributeOptionId;

    /**
     * The multi-attribute spelling of the binding — at most one value per
     * attribute, combined with AND. When present it wins over the singular
     * field above, which stays honored for older clients.
     */
    private java.util.List<Long> variantAttributeOptionIds;

    /** The requested binding under either spelling; never null. */
    public java.util.List<Long> resolvedBindingOptionIds() {
        if (variantAttributeOptionIds != null) {
            return variantAttributeOptionIds;
        }
        return variantAttributeOptionId == null
                ? java.util.List.of() : java.util.List.of(variantAttributeOptionId);
    }

    /** V77 — step within the product; equal numbers run in parallel. */
    private Integer sortOrder;

    /**
     * The new operation is done after this one / before that one; either or
     * both, instead of {@link #sortOrder}. The server gives it a step of its own
     * there and moves the operations it would run into.
     */
    private Long afterOperationId;

    private Long beforeOperationId;

    /**
     * V92 — the type template's placeholder name the cart filled
     * ("Montaža {Navrtka}"), sent only while the name was not edited by hand.
     * Kept only if, filled with this operation's binding, it gives exactly
     * {@link #operationName}; otherwise ignored and the name is plain text.
     */
    @jakarta.validation.constraints.Size(max = 255, message = "Šablon naziva je predugačak.")
    private String operationNameTemplate;
}
