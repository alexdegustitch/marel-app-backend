package com.aleksandarparipovic.marel_app.operation;

import com.aleksandarparipovic.marel_app.display_name.DisplayNameEntityType;
import com.aleksandarparipovic.marel_app.display_name.DisplayNameService;
import com.aleksandarparipovic.marel_app.employee.Employee;
import com.aleksandarparipovic.marel_app.employee.dto.EmployeeDto;
import com.aleksandarparipovic.marel_app.operation.dto.OperationBasicInfoDto;
import com.aleksandarparipovic.marel_app.operation.dto.OperationBindingDto;
import com.aleksandarparipovic.marel_app.operation.dto.OperationDto;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class OperationMapper {

    private final DisplayNameService displayNames;

    /**
     * What the UI shows for an operation, FOR THE CURRENT VIEWER: the viewer's
     * role's own name when one is kept, else the operation's name.
     */
    public String effectiveOpName(Operation o) {
        return displayNames.operationName(o.getId(), o.getOpName());
    }

    public OperationDto toDto(Operation o) {
        OperationDto dto = new OperationDto();
        dto.setId(o.getId());
        dto.setProductId(o.getProduct() == null ? null : o.getProduct().getId());
        // The shown name is the viewer's; the edit forms write standardName back.
        dto.setOperationName(effectiveOpName(o));
        dto.setStandardName(o.getOpName());
        // V92 — a copy in the add-operations cart keeps following the template.
        dto.setOperationNameTemplate(o.getOpNameTemplate());
        dto.setDescription(o.getDescription());
        dto.setMinNorm(o.getMinNorm());
        dto.setMaxNorm(o.getMaxNorm());
        dto.setNormRequired(o.isNormRequired());
        dto.setUnitsPerProduct(o.getUnitsPerProduct());
        dto.setNormDate(o.getNormDate());
        /*
         * A norm entered without a date ON PURPOSE. Carried here too, not only
         * on the grid's row: the product page now writes norms as well, and a
         * bare dash cannot say whether the date is missing or was never meant
         * to be there.
         */
        dto.setNormTemporary(o.isTemporary());
        dto.setWorkCodeCategoryId(o.getWorkCodeCategory() != null ? o.getWorkCodeCategory().getId() : null);

        dto.setSortOrder(o.getSortOrder());
        if (o.getOperationGroup() != null) {
            dto.setOperationGroupId(o.getOperationGroup().getId());
            dto.setOperationGroupName(o.getOperationGroup().getName());
        }
        dto.setGroupDefault(o.isGroupDefault());
        // V89 — the configurator's auto-sync reads the triggers off every row.
        dto.setConditional(o.isConditional());
        dto.setDependsOn(dependsOnRefs(o));
        java.util.List<OperationBindingDto> bindings = bindingDtos(o);
        dto.setBindings(bindings);
        // The singular fields stay filled (first row) for clients from before
        // the multi-attribute binding; the list is the whole truth.
        if (!bindings.isEmpty()) {
            OperationBindingDto first = bindings.get(0);
            dto.setBindingAttributeId(first.attributeId());
            dto.setBindingAttributeName(first.attributeName());
            dto.setBindingOptionId(first.optionId());
            dto.setBindingOptionValue(first.optionValue());
        }
        return dto;
    }

    /** Okidači uslovne operacije; uslov uz grupu je po red za svaku njenu živu mašinu (V100). */
    public java.util.List<com.aleksandarparipovic.marel_app.operation.dto.OperationDependencyRefDto> dependsOnRefs(
            Operation o) {
        return o.getDependsOn().stream()
                .flatMap(d -> d.liveTriggerOperations().stream()
                        .sorted(java.util.Comparator.comparing(Operation::getId))
                        .map(t -> new com.aleksandarparipovic.marel_app.operation.dto.OperationDependencyRefDto(
                                t.getId(), effectiveOpName(t),
                                d.getOperationGroup() == null ? null : d.getOperationGroup().getId(),
                                d.getOperationGroup() == null ? null : d.getOperationGroup().getName())))
                .toList();
    }

    public OperationBasicInfoDto toBasicDto(Operation o){
        Long workCodeCategoryId = o.getWorkCodeCategory() != null ? o.getWorkCodeCategory().getId() : null;
        java.util.List<OperationBindingDto> bindings = bindingDtos(o);
        OperationBindingDto first = bindings.isEmpty() ? null : bindings.get(0);
        return new OperationBasicInfoDto(
                o.getId(), effectiveOpName(o), o.getMinNorm(), workCodeCategoryId,
                o.getOperationGroup() == null ? null : o.getOperationGroup().getId(),
                o.getOperationGroup() == null ? null : o.getOperationGroup().getName(),
                o.isGroupDefault(),
                first == null ? null : first.attributeName(),
                first == null ? null : first.optionId(),
                first == null ? null : first.optionValue(),
                bindings);
    }

    /**
     * The operation's whole binding, one row per attribute, ordered by
     * attribute name so every reader draws the same label.
     */
    public static java.util.List<OperationBindingDto> bindingDtos(Operation o) {
        return o.getVariantBindings().stream()
                .map(b -> new OperationBindingDto(
                        b.getAttribute().getId(),
                        b.getAttribute().getName(),
                        b.getOption().getId(),
                        b.getOption().getValue(),
                        b.getOption().getCode()))
                .sorted(java.util.Comparator.comparing(
                        OperationBindingDto::attributeName,
                        java.text.Collator.getInstance(new java.util.Locale("sr"))))
                .toList();
    }
}
