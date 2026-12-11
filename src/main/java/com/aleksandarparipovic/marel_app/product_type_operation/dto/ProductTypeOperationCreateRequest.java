package com.aleksandarparipovic.marel_app.product_type_operation.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

/**
 * A new template operation for a type. The type is taken from the path, not the
 * body. Only the name is required; the norm defaults are optional suggestions.
 */
@Getter
@Setter
public class ProductTypeOperationCreateRequest {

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

    /** V90 — atributi koji određuju operaciju (bez vrednosti); prazno/odsutno = nijedan. */
    private java.util.List<Long> bindingAttributeIds;

    /** V90 — template grupa zamenjivih mašina, po nazivu; blank/odsutno = bez grupe. */
    @Size(max = 255, message = "Naziv grupe je predugačak.")
    private String groupName;

    /** V90 — da kopija ovog člana postane default žive grupe. Podrazumevano false. */
    private Boolean groupDefault;

    /** V90 — okidači (id-jevi template operacija istog tipa); prazno = obična operacija. */
    private java.util.List<Long> triggerIds;

    /**
     * V100 — okidači koji su cele grupe, po nazivu. Šalje se uz {@code triggerIds}:
     * ta dva polja zajedno su ceo uslov, pa izostavljeno uz poslato drugo = nijedna.
     */
    private java.util.List<String> triggerGroupNames;
}
