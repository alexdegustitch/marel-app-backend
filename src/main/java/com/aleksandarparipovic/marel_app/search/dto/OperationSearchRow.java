package com.aleksandarparipovic.marel_app.search.dto;

/** Minimal operation row for the global search. */
public interface OperationSearchRow {
    Long getId();
    String getOpName();
    Long getProductId();
    String getProductName();
}
