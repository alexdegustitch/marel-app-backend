package com.aleksandarparipovic.marel_app.production_order;

import com.aleksandarparipovic.marel_app.display_name.DisplayNameService;
import com.aleksandarparipovic.marel_app.production_order.dto.ProductionOrderCardRow;
import com.aleksandarparipovic.marel_app.production_order.dto.ProductionOrderDeadlineDto;
import com.aleksandarparipovic.marel_app.production_order.dto.ProductionOrderDetailDto;
import com.aleksandarparipovic.marel_app.production_order.dto.ProductionOrderLineItemDto;
import com.aleksandarparipovic.marel_app.production_order.dto.ProductionOrderLineItemNoteDto;
import com.aleksandarparipovic.marel_app.production_order.dto.ProductionOrderLineItemQuantityDto;
import com.aleksandarparipovic.marel_app.production_order.dto.ProductionOrderOptionDto;
import com.aleksandarparipovic.marel_app.production_order_deadline.ProductionOrderDeadline;
import com.aleksandarparipovic.marel_app.production_order_line_item.ProductionOrderLineItem;
import com.aleksandarparipovic.marel_app.production_order_line_item_note.ProductionOrderLineItemNote;
import com.aleksandarparipovic.marel_app.production_order_line_item_quantity.ProductionOrderLineItemQuantity;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.List;

@Component
@RequiredArgsConstructor
public class ProductionOrderMapper {

    private final DisplayNameService displayNameService;

    ProductionOrderOptionDto toOptionDto(ProductionOrder productionOrder){
        return new ProductionOrderOptionDto(productionOrder.getId(), productionOrder.getCode(), productionOrder.getName());
    }

    public ProductionOrderDeadlineDto toDeadlineDto(ProductionOrderDeadline deadline) {
        return new ProductionOrderDeadlineDto(
                deadline.getId(),
                deadline.getDeadlineOrder(),
                deadline.getDeadlineDateFrom(),
                deadline.getDeadlineDateTo(),
                deadline.getQuantity(),
                deadline.getIsActive()
        );
    }

    public ProductionOrderLineItemQuantityDto toLineItemQuantityDto(ProductionOrderLineItemQuantity quantity) {
        return new ProductionOrderLineItemQuantityDto(
                quantity.getId(),
                quantity.getOrderQuantity(),
                quantity.getQuantity(),
                quantity.getDeliveryDeadline(),
                quantity.getIsActive()
        );
    }

    public ProductionOrderLineItemNoteDto toLineItemNoteDto(ProductionOrderLineItemNote note) {
        return new ProductionOrderLineItemNoteDto(
                note.getId(),
                note.getOrderNote(),
                note.getNote(),
                note.getIsActive(),
                note.getCreatedAt()
        );
    }

    public ProductionOrderLineItemDto toLineItemDto(
            ProductionOrderLineItem lineItem,
            List<ProductionOrderLineItemQuantityDto> quantities,
            List<ProductionOrderLineItemNoteDto> notes
    ) {
        return new ProductionOrderLineItemDto(
                lineItem.getId(),
                lineItem.getProduct().getId(),
                displayNameService.productName(lineItem.getProduct().getId(), lineItem.getProduct().getProductName()),
                lineItem.getProduct().getProductCode(),
                lineItem.getProduct().getCatalogNumber(),
                lineItem.getProductVariant() == null ? null : lineItem.getProductVariant().getId(),
                lineItem.getProductVariant() == null ? null : lineItem.getProductVariant().displayLabel(),
                lineItem.getProductVariant() == null ? null : lineItem.getProductVariant().attributesLabel(),
                lineItem.getProductSubstitute() == null ? null : lineItem.getProductSubstitute().getId(),
                lineItem.getProductSubstitute() == null ? null : lineItem.getProductSubstitute().getName(),
                lineItem.getProductSubstitute() == null ? null : lineItem.getProductSubstitute().getCode(),
                lineItem.getProductSubstitute() == null ? null : lineItem.getProductSubstitute().getCatalogNumber(),
                lineItem.getProductDescription(),
                lineItem.getLineOrder(),
                lineItem.getNote(),
                Boolean.TRUE.equals(lineItem.getSubstitutionAllowed()),
                lineItem.getSubstitutedFrom() == null ? null : lineItem.getSubstitutedFrom().getId(),
                substitutedFromLabel(lineItem.getSubstitutedFrom()),
                lineItem.getSubstitutedAt(),
                lineItem.getSubstitutedBy() == null ? null : lineItem.getSubstitutedBy().getFullName(),
                lineItem.getSubstitutionNote(),
                quantities,
                notes
        );
    }

    /**
     * What the replaced line ordered, for the "Zamena za …" badge: the
     * variant's attributes, or its label, or — on a product without
     * variants, which cannot happen through the substitute flow but can
     * through old data — the product name.
     */
    private String substitutedFromLabel(ProductionOrderLineItem original) {
        if (original == null) {
            return null;
        }
        if (original.getProductVariant() != null) {
            String attributes = original.getProductVariant().attributesLabel();
            return attributes != null ? attributes : original.getProductVariant().displayLabel();
        }
        return original.getProduct() == null ? null
                : displayNameService.productName(original.getProduct().getId(), original.getProduct().getProductName());
    }

    public ProductionOrderCardRow toCardRow(
            ProductionOrder order,
            List<ProductionOrderDeadlineDto> deadlines,
            LocalDate effectiveDeadlineDate,
            Boolean effectiveDeadlineFromLineItem
    ) {
        return new ProductionOrderCardRow(
                order.getId(),
                order.getCode(),
                order.getName(),
                order.getNote(),
                order.getTestingRequired(),
                order.getStatus(),
                order.getDeliveryDeadline(),
                order.getIsHighPriority(),
                order.getIsAnnounced(),
                order.getHasSuccessiveDeliveries(),
                order.getCustomer() != null ? order.getCustomer().getId() : null,
                order.getCustomer() != null ? order.getCustomer().getName() : null,
                effectiveDeadlineDate,
                effectiveDeadlineFromLineItem,
                deadlines
        );
    }

    public ProductionOrderDetailDto toDetailDto(
            ProductionOrder order,
            List<ProductionOrderDeadlineDto> deadlines,
            List<ProductionOrderLineItemDto> lineItems
    ) {
        return new ProductionOrderDetailDto(
                order.getId(),
                order.getCode(),
                order.getName(),
                order.getNote(),
                order.getTestingRequired(),
                order.getStatus(),
                order.getCreationDate(),
                order.getOrderDate(),
                order.getDeliveryDeadline(),
                order.getIsHighPriority(),
                order.getIsAnnounced(),
                order.getHasSuccessiveDeliveries(),
                order.getUser() != null ? order.getUser().getId() : null,
                order.getUser() != null ? order.getUser().getFullName() : null,
                order.getCustomer() != null ? order.getCustomer().getId() : null,
                order.getCustomer() != null ? order.getCustomer().getName() : null,
                deadlines,
                lineItems
        );
    }
}
