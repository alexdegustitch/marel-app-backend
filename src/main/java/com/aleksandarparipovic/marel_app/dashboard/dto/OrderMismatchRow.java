package com.aleksandarparipovic.marel_app.dashboard.dto;

/**
 * One "evidentirano van razrade" row on a board: an OPEN order, an operation
 * its karton records work on, and how many pieces — work the order's submitted
 * razrada never named. The same row on the supervisor's board (whole factory)
 * and the commercial's (their own orders).
 */
public record OrderMismatchRow(
        Long orderId,
        String orderCode,
        String orderName,
        String customerName,
        Long operationId,
        String operationName,
        Long productId,
        String productName,
        long donePieces
) {
    /** The repository's projection, shaped for the boards. */
    public static OrderMismatchRow from(
            com.aleksandarparipovic.marel_app.production_order_progress.OrderProgressQueryRepository.OrderMismatchProjection row) {
        return new OrderMismatchRow(
                row.getOrderId(),
                row.getOrderCode(),
                row.getOrderName(),
                row.getCustomerName(),
                row.getOperationId(),
                row.getOperationName(),
                row.getProductId(),
                row.getProductName(),
                row.getDonePieces() == null ? 0 : row.getDonePieces());
    }
}
