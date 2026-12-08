package com.aleksandarparipovic.marel_app.product_custom_attribute.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

/** The wire shape of a product's own spec lines: one DTO, two requests. */
public final class ProductCustomAttributeDtos {

    private ProductCustomAttributeDtos() {
    }

    public record ProductCustomAttributeDto(
            Long id,
            Long productId,
            String name,
            String unit,
            String value,
            Integer sortOrder
    ) {
    }

    @Getter
    @Setter
    public static class ProductCustomAttributeCreateRequest {

        @NotBlank(message = "Naziv atributa je obavezan.")
        @Size(max = 100, message = "Naziv atributa je predugačak.")
        private String name;

        @Size(max = 30, message = "Jedinica je predugačka.")
        private String unit;

        private String value;

        private Integer sortOrder;
    }

    /** Null means "leave it"; a blank unit or value clears the field. */
    @Getter
    @Setter
    public static class ProductCustomAttributeUpdateRequest {

        @Size(max = 100, message = "Naziv atributa je predugačak.")
        private String name;

        @Size(max = 30, message = "Jedinica je predugačka.")
        private String unit;

        private String value;

        private Integer sortOrder;
    }
}
