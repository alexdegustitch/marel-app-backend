package com.aleksandarparipovic.marel_app.customer.dto;

/**
 * Sets or clears the customer's default mailing list. Its own endpoint rather
 * than a field on the PATCH, because there null already means "leave it" and
 * this value has to be clearable.
 *
 * @param mailingListId the GLOBAL list to preselect for this customer's
 *                      orders; null clears the default
 */
public record SetDefaultMailingListRequest(Long mailingListId) {
}
