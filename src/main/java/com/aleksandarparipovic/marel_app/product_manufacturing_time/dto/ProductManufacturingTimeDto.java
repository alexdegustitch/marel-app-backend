package com.aleksandarparipovic.marel_app.product_manufacturing_time.dto;

import com.aleksandarparipovic.marel_app.display_name.DisplayNameService;
import com.aleksandarparipovic.marel_app.product_manufacturing_time.ProductManufacturingTime;
import com.aleksandarparipovic.marel_app.product_manufacturing_time_operation.dto.ProductManufacturingTimeOperationDto;
import lombok.Getter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

@Getter
public class ProductManufacturingTimeDto {

    private final Long id;
    private final Long userId;
    private final String title;

    /** One note about the calculation as a whole. */
    private final String note;
    private final Long productId;
    private final String productName;

    /** The variant this time is for; both null = product without variants, or "all variants". */
    private final Long productVariantId;
    private final String productVariantLabel;

    private final LocalDate dateOfIssue;

    /**
     * The moment the record was written, clock time included. {@code dateOfIssue}
     * keeps the day; the screen shows this one when it wants the hour too.
     */
    private final OffsetDateTime createdAt;

    private final BigDecimal manufacturingCoefficient;
    private final BigDecimal productsPerHour;

    // Manufacturing time as total seconds; format as mm:ss on the client
    private final Integer manufacturingTimeSeconds;

    /**
     * Whether some request points at this record as its answer. Such a record is
     * shared evidence — the screen greys its delete out and says why.
     */
    private final boolean answersRequests;

    private final List<ProductManufacturingTimeOperationDto> operations;

    public ProductManufacturingTimeDto(ProductManufacturingTime e, List<ProductManufacturingTimeOperationDto> operations,
                                       DisplayNameService displayNames) {
        this(e, operations, false, displayNames);
    }

    public ProductManufacturingTimeDto(
            ProductManufacturingTime e,
            List<ProductManufacturingTimeOperationDto> operations,
            boolean answersRequests,
            DisplayNameService displayNames
    ) {
        this.id = e.getId();
        this.title = e.getTitle();
        this.note = e.getNote();
        this.userId = e.getUser().getId();
        this.productId = e.getProduct().getId();
        // The stored column keeps the snapshot's standard name; the viewer's
        // role name is applied only here, on the way to the screen.
        this.productName = displayNames.productName(productId, e.getProductName());
        this.productVariantId = e.getProductVariant() == null ? null : e.getProductVariant().getId();
        this.productVariantLabel = e.getProductVariant() == null ? null : e.getProductVariant().displayLabel();
        this.dateOfIssue = e.getDateOfIssue();
        this.createdAt = e.getCreatedAt();
        this.manufacturingCoefficient = e.getManufacturingCoefficient();
        this.productsPerHour = e.getProductsPerHour();
        this.manufacturingTimeSeconds = e.getManufacturingTimeSeconds();
        this.answersRequests = answersRequests;
        this.operations = operations;
    }
}
