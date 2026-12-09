package com.aleksandarparipovic.marel_app.manufacturing_time_request.dto;

import com.aleksandarparipovic.marel_app.manufacturing_time_request.ManufacturingTimeRequestType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

/**
 * Everything a requester may supply. Status, creator, timestamps and assignment
 * are all derived server-side.
 */
@Getter
@Setter
public class ManufacturingTimeRequestCreateRequest {

    @NotNull(message = "Proizvod je obavezan")
    private Long productId;

    @NotNull(message = "Tip zahteva je obavezan")
    private ManufacturingTimeRequestType requestType;

    @NotBlank(message = "Opis je obavezan")
    @Size(max = 2000, message = "Opis može imati najviše 2000 karaktera")
    private String description;

    /** Required for every type except CREATE; validated in the service. */
    private Long targetManufacturingTimeId;

    /**
     * Optional: the production-order line the request was raised on. When it is
     * set, {@code productId} must be that line's product — the service refuses a
     * mismatch rather than quietly picking one of the two.
     */
    private Long productionOrderLineItemId;

    /**
     * Optional: the sample-order line the request was raised on. Same rule as
     * above — when it is set, {@code productId} must be that line's product.
     *
     * <p>Sending both this and {@code productionOrderLineItemId} is refused: a
     * request has one occasion, and picking one of the two for the caller would
     * file the request against an order nobody named.
     */
    private Long sampleOrderLineItemId;

    /**
     * Optional (V96): the attribute values of the variant the request asks
     * about, one per attribute — every required attribute, or none at all
     * (= the product as a whole). Ignored when the request is raised on an
     * order line: that line already names its variant.
     */
    private java.util.List<Long> variantOptionIds;
}
