package com.aleksandarparipovic.marel_app.operation.dto;

import java.time.LocalDate;
import java.util.List;

/**
 * How much of one operation was done, window by window — what the operation
 * page shows as a row of tiles: today, yesterday, the last 7 and 30 days, six
 * months, a year and all time. Every window is present, worked or not.
 */
public record OperationOutputSummaryDto(
        List<Window> windows,
        /** The first day the operation was worked; null when never. */
        LocalDate firstWorkDate,
        /** The last day the operation was worked; null when never. */
        LocalDate lastWorkDate
) {
    /**
     * One window. {@code key} is one of TODAY, YESTERDAY, DAYS_7, DAYS_30,
     * MONTHS_6, YEAR, ALL; the screen names it.
     */
    public record Window(String key, long quantity, long scrap, long entries, long workers) {
    }
}
