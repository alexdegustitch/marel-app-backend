package com.aleksandarparipovic.marel_app.analytics;

import com.aleksandarparipovic.marel_app.analytics.dto.AnalyticsOverviewDto.ScaleBin;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Counts subjects along the performance scale in two-percent steps.
 *
 * <p>The steps never straddle a limit the factory acts on (80, 90, 100). Below the norm a step
 * holds its lower edge, so 80 % and 90 % already belong to the better zone; exactly 100 % is at
 * the norm, and only more than that is above it. The client derives its zone counts from the
 * steps, and a click on a zone filters by the same limits, so the two have to agree.
 */
public final class PerformanceScale {

    static final int FROM = 60;
    static final int TO = 130;
    private static final int STEP = 2;
    private static final int MAX_NAMES = 6;
    private static final BigDecimal NORM = BigDecimal.valueOf(100);

    private record Bin(int[] count, List<String> names) {
    }

    private final Map<Integer, Bin> bins = new TreeMap<>();

    public void add(BigDecimal performancePct, String name) {
        Bin bin = bins.computeIfAbsent(stepOf(performancePct), key -> new Bin(new int[1], new ArrayList<>()));
        bin.count()[0]++;
        if (bin.names().size() < MAX_NAMES) bin.names().add(name);
    }

    public List<ScaleBin> toBins() {
        return bins.entrySet().stream()
                .map(e -> new ScaleBin(e.getKey(), e.getKey() + STEP, e.getValue().count()[0], List.copyOf(e.getValue().names())))
                .toList();
    }

    /** Lower edge of the step a figure falls in; what is off the scale goes to its end. */
    static int stepOf(BigDecimal pct) {
        int sign = pct.compareTo(NORM);
        if (sign == 0) return 100 - STEP;
        BigDecimal steps = pct.divide(BigDecimal.valueOf(STEP), 0, sign > 0 ? RoundingMode.CEILING : RoundingMode.FLOOR);
        int from = steps.intValue() * STEP - (sign > 0 ? STEP : 0);
        return Math.max(FROM, Math.min(TO - STEP, from));
    }
}
