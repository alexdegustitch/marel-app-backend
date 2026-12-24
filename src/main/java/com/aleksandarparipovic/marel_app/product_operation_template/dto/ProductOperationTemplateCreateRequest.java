package com.aleksandarparipovic.marel_app.product_operation_template.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

/**
 * A new template operation for a product. The product is taken from the path, not the
 * body. Only the name is required; the norm defaults are optional suggestions.
 */
@Getter
@Setter
public class ProductOperationTemplateCreateRequest {

    @NotBlank(message = "Naziv operacije je obavezan.")
    @Size(max = 255, message = "Naziv operacije je predugačak.")
    private String opName;

    private String description;

    private Integer defaultMinNorm;

    private Integer defaultMaxNorm;

    private Integer defaultUnitsPerProduct;

    private Long workCodeCategoryId;

    /** Whether a copied operation requires a norm. Defaults to true when absent. */
    private Boolean normRequired;

    private Integer sortOrder;

    /** atributi koji određuju operaciju (bez vrednosti); prazno/odsutno = nijedan. */
    private java.util.List<Long> bindingAttributeIds;

    /** template grupa zamenjivih mašina, po nazivu; blank/odsutno = bez grupe. */
    @Size(max = 255, message = "Naziv grupe je predugačak.")
    private String groupName;

    /** da kopija ovog člana postane default žive grupe. Podrazumevano false. */
    private Boolean groupDefault;

    /** okidači (id-jevi template operacija istog proizvoda); prazno = obična operacija. */
    private java.util.List<Long> triggerIds;

    /**
     * okidači koji su cele grupe, po nazivu. Šalje se uz {@code triggerIds}:
     * ta dva polja zajedno su ceo uslov, pa izostavljeno uz poslato drugo = nijedna.
     */
    private java.util.List<String> triggerGroupNames;
}
