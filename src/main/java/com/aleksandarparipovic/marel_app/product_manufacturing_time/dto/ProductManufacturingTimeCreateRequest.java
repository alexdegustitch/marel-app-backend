package com.aleksandarparipovic.marel_app.product_manufacturing_time.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

@Getter
@Setter
public class ProductManufacturingTimeCreateRequest {

    @NotNull
    private Long productId;

    /**
     * The variant this time is for (V78). Null on a product WITH variants is
     * legal and means "all variants" — the configurator offers the union and
     * the excluded flags pick what counts.
     */
    private Long productVariantId;

    /**
     * Instead of an id (2026-12-09): the attribute values the calculator was
     * narrowed by — every required attribute. The service finds or makes the
     * variant by signature, so a combination nobody ordered yet can still get
     * its time. Wins over {@link #productVariantId} when both are sent.
     */
    private java.util.List<Long> variantOptionIds;

    @NotBlank
    private String title;

    /** One note about the calculation as a whole. */
    private String note;

    @NotBlank
    private String productName;

    private BigDecimal manufacturingCoefficient;
    private BigDecimal productsPerHour;
    private Integer manufacturingTimeSeconds;

    @Valid
    private List<ProductManufacturingTimeOperationRequest> operations = new ArrayList<>();
}
