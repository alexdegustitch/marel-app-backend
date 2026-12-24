package com.aleksandarparipovic.marel_app.product_operation_template;

import com.aleksandarparipovic.marel_app.product_operation_template.dto.ProductOperationTemplateDto;
import org.springframework.stereotype.Component;

@Component
@lombok.RequiredArgsConstructor
public class ProductOperationTemplateMapper {

    private final ProductOperationTemplateRepository repository;

    public ProductOperationTemplateDto toDto(ProductOperationTemplate o) {
        if (o == null) return null;

        return ProductOperationTemplateDto.builder()
                .id(o.getId())
                .productId(o.getProduct() != null ? o.getProduct().getId() : null)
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
                        .map(b -> new ProductOperationTemplateDto.BindingAttributeRef(
                                b.getAttribute().getId(), b.getAttribute().getName()))
                        .sorted(java.util.Comparator.comparing(
                                ProductOperationTemplateDto.BindingAttributeRef::attributeName,
                                java.text.Collator.getInstance(java.util.Locale.of("sr"))))
                        .toList())
                .groupName(o.getGroupName())
                .groupDefault(o.getGroupDefault())
                .conditional(o.getConditional())
                .dependsOn(o.getDependsOn().stream()
                        .flatMap(d -> d.getTriggerGroupName() == null
                                ? java.util.stream.Stream.of(new ProductOperationTemplateDto.DependencyRef(
                                        d.getOperation().getId(), d.getOperation().getOpName(), null))
                                : repository.findGroupMembers(d.getProductId(), d.getTriggerGroupName())
                                        .stream()
                                        .map(m -> new ProductOperationTemplateDto.DependencyRef(
                                                m.getId(), m.getOpName(), m.getGroupName())))
                        .sorted(java.util.Comparator.comparing(
                                ProductOperationTemplateDto.DependencyRef::templateOperationId))
                        .toList())
                .build();
    }
}
