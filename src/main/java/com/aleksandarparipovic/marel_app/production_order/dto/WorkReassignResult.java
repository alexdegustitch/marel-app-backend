package com.aleksandarparipovic.marel_app.production_order.dto;

/** What the move did, for the confirmation toast. */
public record WorkReassignResult(
        int movedCount,
        long movedPieces,
        Long targetOrderId,
        String targetOrderCode
) {
}
