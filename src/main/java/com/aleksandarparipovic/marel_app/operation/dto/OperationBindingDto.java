package com.aleksandarparipovic.marel_app.operation.dto;

/**
 * One row of an operation's binding: the attribute value the operation exists
 * for. An operation carries at most one row per attribute (AND-semantics
 * across rows); no rows = the operation applies to every variant of its
 * product.
 */
public record OperationBindingDto(
        Long attributeId,
        String attributeName,
        Long optionId,
        String optionValue,
        /** V91 short code of the value (null when it has none) - shown beside the operation name. */
        String optionCode
) {
}
