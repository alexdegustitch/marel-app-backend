package com.aleksandarparipovic.marel_app.customer.dto;

/**
 * A customer as a picker offers them.
 *
 * <p>Carries the code as well as the name, because two customers can honestly
 * share a name — a group and its subsidiary — and the code is what tells them
 * apart in a dropdown that has room for nothing else.
 */
public record CustomerOptionDto(
        Long id,
        String name,
        String code,
        /**
         * The customer's starred mailing list, carried here so the order form
         * can select it the moment the customer is picked, without a second
         * request. Null = nothing to select.
         */
        Long defaultMailingListId,
        /**
         * Every list defined for the customer that an order can use, the starred
         * one first. Ids only: this endpoint is open to everyone signed in, and
         * the form names the lists its user may read.
         */
        java.util.List<Long> mailingListIds
) {}
