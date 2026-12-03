package com.aleksandarparipovic.marel_app.production_order.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.List;

/**
 * "Dodeli drugom nalogu": these work logs of the addressed order move to
 * {@code targetOrderId}. Record-keeping only — the order a log points at plays
 * no part in pay or performance, so nothing is recalculated; the progress of
 * both orders changes because it is computed from the logs at read time.
 */
public record WorkReassignRequest(
        @NotNull Long targetOrderId,
        @NotEmpty List<Long> workLogIds
) {
}
