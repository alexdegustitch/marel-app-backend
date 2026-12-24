package com.aleksandarparipovic.marel_app.product_copy;

import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;

import java.util.List;

/** What to take over from another product. Everything is off unless asked for. */
@Getter
@Setter
public class ProductCopyRequest {

    @NotNull(message = "Izaberite proizvod iz kog se preuzima.")
    private Long sourceProductId;

    /** The names and units of the technical data; with {@link #specValues}, what is filled in too. */
    private boolean specLines;
    private boolean specValues;

    /** Every live attribute with its live values. */
    private boolean variantAttributes;

    /** Operations bring the attribute values they are bound to, their machine groups and conditions. */
    private boolean operations;
    /** Only these operations; null = all live ones. */
    private List<Long> operationIds;

    /** The live template operations, with the attributes they name and all of their values. */
    private boolean operationTemplates;

    /** Without it the operations arrive with no norm, and none required. */
    private boolean norms;
}
