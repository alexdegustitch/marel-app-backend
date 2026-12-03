package com.aleksandarparipovic.marel_app.production_order.dto;

import java.time.Instant;
import java.time.LocalDate;

/**
 * One work log behind an order's "van razrade" row — enough for the reader to
 * recognise the entry (who, when, how much) and decide whether it moves.
 */
public record OutOfScopeLogRow(
        Long workLogId,
        Long employeeId,
        String employeeName,
        LocalDate workDate,
        Instant startAt,
        Instant endAt,
        Integer durationMin,
        Integer quantity,
        Integer scrap
) {
}
