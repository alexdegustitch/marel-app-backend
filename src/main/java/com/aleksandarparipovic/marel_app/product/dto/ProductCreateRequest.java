package com.aleksandarparipovic.marel_app.product.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class ProductCreateRequest {

    @NotBlank(message = "Naziv proizvoda je obavezan.")
    @Size(max = 255, message = "Naziv proizvoda može imati najviše 255 znakova.")
    private String productName;

    @Size(max = 100, message = "Šifra proizvoda može imati najviše 100 znakova.")
    private String productCode;

    @Size(max = 1000, message = "Opis može imati najviše 1000 znakova.")
    private String description;

    /** V113 — required unless the product is internal; a chosen type brings its own. */
    private Long familyId;

    /** First half of the "Kod" (the subtype is the second). Ignored when a type is chosen — its code wins. */
    @Size(max = 50, message = "Kod je predugačak.")
    private String baseCode;

    /** Free label shared by related products; blank = the product's own name. */
    @Size(max = 255, message = "Naziv grupe je predugačak.")
    private String productGroup;

    @Size(max = 1000, message = "Standard je predugačak.")
    private String standard;

    @Size(max = 2000, message = "Napomena je predugačka.")
    private String note;

    // Catalogue placement + fields. Optional.
    private Long productTypeId;

    @Size(max = 50, message = "Kataloški broj je predugačak.")
    private String catalogNumber;

    @Size(max = 50, message = "Podtip je predugačak.")
    private String subtype;

    @Size(max = 255, message = "Ime nadzornika je predugačko.")
    private String supervisorName;

    /** TRUE marks an INTERNI proizvod — never allowed on an order line item. */
    private Boolean virtual;
}
