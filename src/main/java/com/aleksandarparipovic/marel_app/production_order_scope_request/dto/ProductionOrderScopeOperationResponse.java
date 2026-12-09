package com.aleksandarparipovic.marel_app.production_order_scope_request.dto;

/**
 * One operation of a covered line's product, as the completion modal shows it.
 *
 * <p>Before anything is saved these come from the product's catalogue with
 * {@code needed} true and the catalogue quantity in both quantity fields — the
 * proposal the processor edits. After a save they are the decided rows, and
 * {@code unitsPerProductSnapshot} is what the catalogue said at the time, so an
 * override is visible as an override.
 */
public record ProductionOrderScopeOperationResponse(
        Long operationId,
        String operationName,
        boolean needed,
        Integer unitsPerProductSnapshot,
        Integer unitsPerProduct,
        /**
         * Set when the row stands for a GROUP of interchangeable machines: the
         * razrada decides the job once, and work on any member counts toward it
         * (progress pools by COALESCE(group, operation)). {@code operationId} is
         * then the representative member — the group's default where it has one.
         */
        String groupName,
        /** The group's members that apply to the line's variant; empty for a plain operation. */
        java.util.List<String> groupMembers,
        /**
         * V89 — null for an ordinary operation. For a CONDITIONAL one: the
         * {@code operationId}s of the rows it goes with (OR). When none of them
         * is needed, neither is this one; an empty list means none of its
         * triggers applies to this line at all.
         */
        java.util.List<Long> triggerOperationIds
) {
}
