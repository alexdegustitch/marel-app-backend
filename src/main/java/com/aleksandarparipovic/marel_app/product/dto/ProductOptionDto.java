package com.aleksandarparipovic.marel_app.product.dto;

public record ProductOptionDto (
    Long id,
    String name,
    /** An INTERNI proizvod: the order forms' pickers leave it out, the karton keeps it. */
    Boolean isVirtual,
    /**
     * V88: the live, switched-on substitute codes and catalogue numbers of this
     * product, so a picker's search finds the product by any of its identities.
     * Null/empty on a product without substitutes.
     */
    java.util.List<String> substituteCodes
){
    public ProductOptionDto(Long id, String name, Boolean isVirtual) {
        this(id, name, isVirtual, null);
    }
}
