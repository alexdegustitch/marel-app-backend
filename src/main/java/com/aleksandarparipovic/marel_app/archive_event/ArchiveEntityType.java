package com.aleksandarparipovic.marel_app.archive_event;

/**
 * What kind of object an archive event is about.
 *
 * <p>The archivable things a reader opens a PAGE for. Lookups (bonus
 * categories, performance marks, variant attributes…) archive too, but their
 * šifarnik rows have no page of their own to print a history on — they join
 * here the day they need to, by gaining a constant, not by redesign.
 */
public enum ArchiveEntityType {
    OPERATION,
    PRODUCT,
    EMPLOYEE,
    CUSTOMER,
    EMPLOYEE_RECORD,
    PRODUCT_FAMILY,
    PRODUCT_TYPE;

    /** The path segment the frontend sends, e.g. {@code operation}. */
    public static ArchiveEntityType fromPathSegment(String segment) {
        return valueOf(segment.trim().toUpperCase().replace('-', '_'));
    }
}
