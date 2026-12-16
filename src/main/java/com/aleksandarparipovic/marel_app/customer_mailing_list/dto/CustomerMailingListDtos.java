package com.aleksandarparipovic.marel_app.customer_mailing_list.dto;

import jakarta.validation.constraints.NotNull;

/** The words of a customer's mailing lists. */
public final class CustomerMailingListDtos {

    private CustomerMailingListDtos() {
    }

    /** One list of the customer's, addressed by the LIST's id. */
    public record Row(
            Long mailingListId,
            String name,
            boolean primary,
            /** False once the list was archived or stopped being global — the order form skips it. */
            boolean usable
    ) {
    }

    public record AddRequest(
            @NotNull(message = "Mejling lista je obavezna.")
            Long mailingListId
    ) {
    }
}
