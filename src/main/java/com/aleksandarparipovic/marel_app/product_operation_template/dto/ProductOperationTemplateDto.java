package com.aleksandarparipovic.marel_app.product_operation_template.dto;

import lombok.Builder;
import lombok.Getter;

import java.util.List;

/**
 * A template operation as the product page and the picker see it. The norm fields
 * are the SUGGESTED defaults an operation starts from, not a live norm; the
 * attributes come without values, which are chosen when an operation is made.
 */
@Getter
@Builder
public class ProductOperationTemplateDto {

    private Long id;
    private Long productId;
    private String opName;
    private String description;
    private Integer defaultMinNorm;
    private Integer defaultMaxNorm;
    private Integer defaultUnitsPerProduct;
    private Long workCodeCategoryId;
    private Boolean normRequired;
    private Integer sortOrder;
    private Boolean active;

    /** Atributi koji određuju operaciju — bez vrednosti (biraju se pri kopiranju). */
    private List<BindingAttributeRef> bindingAttributes;

    /** Template grupa zamenjivih mašina; null = bez grupe. */
    private String groupName;

    /** Član koga kopija postavlja za default žive grupe (kad je povučen). */
    private Boolean groupDefault;

    /** true ⇔ operacija ide samo uz svoje okidače ({@link #dependsOn}). */
    private Boolean conditional;

    /** Okidači ove uslovne operacije — druge template operacije istog proizvoda. */
    private List<DependencyRef> dependsOn;

    public record BindingAttributeRef(Long attributeId, String attributeName) {}

    /**
     * Okidač. Uslov uz celu grupu stiže kao po jedan red za svaku njenu
     * mašinu, sa istim {@code groupName}; null = uslov uz baš tu operaciju.
     */
    public record DependencyRef(Long templateOperationId, String opName, String groupName) {}
}
