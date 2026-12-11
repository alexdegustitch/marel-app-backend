package com.aleksandarparipovic.marel_app.product_type_operation;

import com.aleksandarparipovic.marel_app.product_type_operation.dto.ProductTypeOperationDto;
import org.springframework.stereotype.Component;

@Component
@lombok.RequiredArgsConstructor
public class ProductTypeOperationMapper {

    private final ProductTypeOperationRepository repository;

    public ProductTypeOperationDto toDto(ProductTypeOperation o) {
        if (o == null) return null;

        return ProductTypeOperationDto.builder()
                .id(o.getId())
                .productTypeId(o.getProductType() != null ? o.getProductType().getId() : null)
                .opName(o.getOpName())
                .description(o.getDescription())
                .defaultMinNorm(o.getDefaultMinNorm())
                .defaultMaxNorm(o.getDefaultMaxNorm())
                .defaultUnitsPerProduct(o.getDefaultUnitsPerProduct())
                .workCodeCategoryId(o.getWorkCodeCategory() != null ? o.getWorkCodeCategory().getId() : null)
                .normRequired(o.getNormRequired())
                .sortOrder(o.getSortOrder())
                .active(o.getIsActive())
                .bindingAttributes(o.getBindingAttributes().stream()
                        .map(b -> new ProductTypeOperationDto.BindingAttributeRef(
                                b.getAttribute().getId(), b.getAttribute().getName()))
                        .sorted(java.util.Comparator.comparing(
                                ProductTypeOperationDto.BindingAttributeRef::attributeName,
                                java.text.Collator.getInstance(java.util.Locale.of("sr"))))
                        .toList())
                .groupName(o.getGroupName())
                .groupDefault(o.getGroupDefault())
                .conditional(o.getConditional())
                .dependsOn(o.getDependsOn().stream()
                        .flatMap(d -> d.getTriggerGroupName() == null
                                ? java.util.stream.Stream.of(new ProductTypeOperationDto.DependencyRef(
                                        d.getOperation().getId(), d.getOperation().getOpName(), null))
                                : repository.findGroupMembers(d.getProductTypeId(), d.getTriggerGroupName())
                                        .stream()
                                        .map(m -> new ProductTypeOperationDto.DependencyRef(
                                                m.getId(), m.getOpName(), m.getGroupName())))
                        .sorted(java.util.Comparator.comparing(
                                ProductTypeOperationDto.DependencyRef::templateOperationId))
                        .toList())
                .build();
    }
}
