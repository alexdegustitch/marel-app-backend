package com.aleksandarparipovic.marel_app.analytics.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * What a report adds up to, and where its subjects stand against the norm.
 *
 * @param totals      the whole filtered work in one row
 * @param subjects    how many workers / products / operations / days there are
 * @param withoutRate how many of them have no approved performance, and so are not on the scale
 * @param scale       the subjects counted in two-percent steps; empty for the days report
 * @param days        the days of the period, or its months when it is long; days report only
 */
public record AnalyticsOverviewDto(
        Totals totals,
        int subjects,
        int withoutRate,
        List<ScaleBin> scale,
        List<DayPoint> days) {

    public record Totals(
            long sumQuantity,
            long sumScrap,
            long sumDurationMin,
            BigDecimal avgPerHour,
            BigDecimal defectPct,
            BigDecimal avgPerformancePct) {
    }

    /** @param names the first few, alphabetically; {@code count} says how many there are */
    public record ScaleBin(int from, int to, int count, List<String> names) {
    }

    /** @param date "YYYY-MM-DD", or "YYYY-MM" when the period is told in months */
    public record DayPoint(String date, long sumDurationMin, long sumQuantity, BigDecimal avgPerformancePct) {
    }
}
