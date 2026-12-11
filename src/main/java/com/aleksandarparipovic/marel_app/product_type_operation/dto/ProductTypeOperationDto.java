package com.aleksandarparipovic.marel_app.product_type_operation.dto;

import lombok.Builder;
import lombok.Getter;

import java.util.List;

/**
 * A template operation as the admin screen and the "copy from type" picker see it.
 * The norm fields are the SUGGESTED defaults a copy starts from, not a live norm.
 *
 * <p>V90 adds what the copy flow materializes on the product: the attributes that
 * determine the operation (binding WITHOUT values — the value is chosen at copy
 * time), the template group of interchangeable machines, and the dependencies
 * between template operations.
 */
@Getter
@Builder
public class ProductTypeOperationDto {

    private Long id;
    private Long productTypeId;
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

    /** Okidači ove uslovne operacije — druge template operacije istog tipa. */
    private List<DependencyRef> dependsOn;

    public record BindingAttributeRef(Long attributeId, String attributeName) {}

    /**
     * Okidač. Uslov uz celu grupu (V100) stiže kao po jedan red za svaku njenu
     * mašinu, sa istim {@code groupName}; null = uslov uz baš tu operaciju.
     */
    public record DependencyRef(Long templateOperationId, String opName, String groupName) {}
}
