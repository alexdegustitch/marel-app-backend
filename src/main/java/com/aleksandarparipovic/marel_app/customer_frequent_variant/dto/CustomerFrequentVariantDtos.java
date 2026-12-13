package com.aleksandarparipovic.marel_app.customer_frequent_variant.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.OffsetDateTime;

/** The frequent-variant resource's words, kept together the way the deletion DTOs are. */
public final class CustomerFrequentVariantDtos {

    private CustomerFrequentVariantDtos() {
    }

    /**
     * One marked variant, said so a picker can print it without another
     * request: the product's name and code, the variant both ways a screen
     * shows variants (label and attribute list), and the usual note.
     */
    public record Row(
            Long id,
            Long productId,
            String productName,
            String productCode,
            Long productVariantId,
            String variantLabel,
            String variantAttributes,
            String note,
            boolean primary,
            OffsetDateTime createdAt
    ) {
    }

    public record CreateRequest(
            @NotNull(message = "Proizvod je obavezan.")
            Long productId,
            /** Optional (V105): without it the row is a note-only habit. */
            Long productVariantId,
            @Size(max = 2000, message = "Napomena je predugačka.")
            String note,
            /** Null = primary only if the product has no primary yet. */
            Boolean primary
    ) {
    }

    /**
     * Only the note can change; a different variant is a different row, and
     * "primary" moves through its own endpoint (PUT .../{id}/primary).
     */
    public record UpdateRequest(
            @Size(max = 2000, message = "Napomena je predugačka.")
            String note
    ) {
    }
}
