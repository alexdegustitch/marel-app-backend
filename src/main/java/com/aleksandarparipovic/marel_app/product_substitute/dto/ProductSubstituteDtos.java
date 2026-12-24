package com.aleksandarparipovic.marel_app.product_substitute.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Builder;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDate;

/** The wire shape of substitute products (V88): one DTO, two requests. */
public final class ProductSubstituteDtos {

    private ProductSubstituteDtos() {
    }

    @Getter
    @Builder
    public static class ProductSubstituteDto {
        private Long id;
        private Long productId;
        private String name;
        private String code;
        private String catalogNumber;
        /** The manual switch; independent of archiving and of the window. */
        private Boolean active;
        private LocalDate validFrom;
        private LocalDate validTo;
        private String note;
        private boolean archived;
        /** An order line holds it — kept visible even if later archived. */
        private boolean inUse;
    }

    @Getter
    @Setter
    public static class ProductSubstituteCreateRequest {
        @NotBlank(message = "Naziv zamenskog proizvoda je obavezan.")
        @Size(max = 255, message = "Naziv zamenskog proizvoda je predugačak.")
        private String name;
        /** Code and catalogue number are both required (V98); the service holds that. */
        @Size(max = 100, message = "Kod je predugačak.")
        private String code;
        @Size(max = 50, message = "Kataloški broj je predugačak.")
        private String catalogNumber;
        /** Null reads as true. */
        private Boolean active;
        private LocalDate validFrom;
        private LocalDate validTo;
        @Size(max = 2000, message = "Napomena je predugačka.")
        private String note;
    }

    /** A product entered by mistake becomes a substitute of {@code targetProductId}. */
    @Getter
    @Setter
    public static class ProductToSubstituteRequest {
        @NotNull(message = "Izaberite proizvod čiji je ovo zamenski.")
        private Long targetProductId;
        @NotBlank(message = "Naziv zamenskog proizvoda je obavezan.")
        @Size(max = 255, message = "Naziv zamenskog proizvoda je predugačak.")
        private String name;
        /** Both identifiers are required, as for any new substitute. */
        @Size(max = 100, message = "Kod je predugačak.")
        private String code;
        @Size(max = 50, message = "Kataloški broj je predugačak.")
        private String catalogNumber;
        @Size(max = 2000, message = "Napomena je predugačka.")
        private String note;
    }

    /**
     * Null means "leave it"; a blank string clears an optional field — except
     * the name, which may not end up blank, and the identifiers: code and
     * catalogue number must both be present after the edit (V98).
     */
    @Getter
    @Setter
    public static class ProductSubstituteUpdateRequest {
        @Size(max = 255, message = "Naziv zamenskog proizvoda je predugačak.")
        private String name;
        @Size(max = 100, message = "Kod je predugačak.")
        private String code;
        @Size(max = 50, message = "Kataloški broj je predugačak.")
        private String catalogNumber;
        private Boolean active;
        /** The window: sent as a pair by the form; {@code clearValidFrom}/{@code clearValidTo} erase. */
        private LocalDate validFrom;
        private LocalDate validTo;
        private Boolean clearValidFrom;
        private Boolean clearValidTo;
        @Size(max = 2000, message = "Napomena je predugačka.")
        private String note;
    }
}
