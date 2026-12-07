package com.aleksandarparipovic.marel_app.production_order.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDate;
import java.util.List;

// Same shape as ProductionOrderCreateRequest, minus `code` — the order code is
// immutable once created.
public record ProductionOrderUpdateRequest(
        @NotBlank String name,
        /**
         * The whole form is sent on every save, as with every other field here,
         * so null CLEARS the customer rather than leaving it alone.
         */
        Long customerId,
        String note,
        Boolean testingRequired,
        LocalDate creationDate,
        LocalDate orderDate,
        String deliveryDeadline,
        Boolean isHighPriority,
        Boolean isAnnounced,
        Boolean hasSuccessiveDeliveries,
        List<@Valid DeadlineRequest> deadlines,
        List<@Valid LineItemRequest> lineItems
) {
    public record DeadlineRequest(
            LocalDate deadlineDateFrom,
            @NotNull LocalDate deadlineDateTo,
            Integer quantity
    ) {}

    public record LineItemRequest(
            @NotNull Long productId,
            /** Required when the product has live variants; a different variant is a different line. */
            Long productVariantId,
            /** V88: which identity of the product is ordered; NULL = the main product itself. */
            Long productSubstituteId,
            String description,
            String note,
            Integer lineOrder,
            /** V82: the customer accepts another variant on this line. Null reads as false. */
            Boolean substitutionAllowed,
            List<@Valid QuantityRequest> quantities
    ) {}

    public record QuantityRequest(
            @NotNull @Min(1) Integer quantity,
            LocalDate deliveryDeadline
    ) {}
}
