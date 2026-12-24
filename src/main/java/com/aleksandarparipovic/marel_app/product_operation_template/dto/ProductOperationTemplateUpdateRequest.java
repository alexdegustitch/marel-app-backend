package com.aleksandarparipovic.marel_app.product_operation_template.dto;

import jakarta.validation.constraints.Size;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;

/**
 * Null means "leave it". The template stays with its product. This is a
 * partial edit, so a field absent from the body is not touched.
 *
 * <p>The suggested norm, the units and the work category may also be CLEARED, and
 * for them an explicit {@code null} means exactly that. Jackson calls a setter only
 * for a field the body carries, so the setter having run is what tells "cleared"
 * from "not mentioned".
 */
@Getter
@Setter
public class ProductOperationTemplateUpdateRequest {

    @Size(max = 255, message = "Naziv operacije je predugačak.")
    private String opName;

    private String description;

    private Integer defaultMinNorm;

    private Integer defaultMaxNorm;

    private Integer defaultUnitsPerProduct;

    private Long workCodeCategoryId;

    private Boolean normRequired;

    private Integer sortOrder;

    private Boolean active;

    /** null = ne diraj; prazna lista = skini sve atribute. */
    private java.util.List<Long> bindingAttributeIds;

    /** null = ne diraj; blank ("") = izvadi iz grupe. */
    @Size(max = 255, message = "Naziv grupe je predugačak.")
    private String groupName;

    /** null = ne diraj; true prebacuje default na ovog člana. */
    private Boolean groupDefault;

    /** null = ne diraj; prazna lista = vrati u običnu operaciju. */
    private java.util.List<Long> triggerIds;

    /**
     * okidači koji su cele grupe, po nazivu. Šalje se uz {@code triggerIds}:
     * ta dva polja zajedno su ceo uslov, pa izostavljeno uz poslato drugo = nijedna.
     */
    private java.util.List<String> triggerGroupNames;

    @Setter(AccessLevel.NONE)
    private boolean defaultMinNormSent;
    @Setter(AccessLevel.NONE)
    private boolean defaultMaxNormSent;
    @Setter(AccessLevel.NONE)
    private boolean defaultUnitsPerProductSent;
    @Setter(AccessLevel.NONE)
    private boolean workCodeCategoryIdSent;

    public void setDefaultMinNorm(Integer defaultMinNorm) {
        this.defaultMinNorm = defaultMinNorm;
        this.defaultMinNormSent = true;
    }

    public void setDefaultMaxNorm(Integer defaultMaxNorm) {
        this.defaultMaxNorm = defaultMaxNorm;
        this.defaultMaxNormSent = true;
    }

    public void setDefaultUnitsPerProduct(Integer defaultUnitsPerProduct) {
        this.defaultUnitsPerProduct = defaultUnitsPerProduct;
        this.defaultUnitsPerProductSent = true;
    }

    public void setWorkCodeCategoryId(Long workCodeCategoryId) {
        this.workCodeCategoryId = workCodeCategoryId;
        this.workCodeCategoryIdSent = true;
    }
}
