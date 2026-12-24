package com.aleksandarparipovic.marel_app.product.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Renaming a product group everywhere it is used. */
public record ProductGroupRenameRequest(
        @NotBlank(message = "Naziv grupe je obavezan.") String from,
        @NotBlank(message = "Novi naziv grupe je obavezan.")
        @Size(max = 255, message = "Naziv grupe je predugačak.") String to
) {
}
