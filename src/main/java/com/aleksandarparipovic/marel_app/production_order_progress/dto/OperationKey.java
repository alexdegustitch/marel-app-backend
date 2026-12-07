package com.aleksandarparipovic.marel_app.production_order_progress.dto;

/**
 * An operation's aggregation key material: its group, when it is in one, and
 * whether it is CONDITIONAL (V89 — required only through its triggers).
 */
public record OperationKey(Long operationGroupId, String operationGroupName, boolean conditional) {

    /** Obična (bezuslovna) operacija — oblik koji je postojao pre V89. */
    public OperationKey(Long operationGroupId, String operationGroupName) {
        this(operationGroupId, operationGroupName, false);
    }
}
