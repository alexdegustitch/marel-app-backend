package com.aleksandarparipovic.marel_app.work_code.dto;

import java.math.BigDecimal;

/**
 * @param no          the stable category code. Never translated — it is an
 *                    identifier, not a label.
 * @param name        the default-locale name, held on the master row.
 * @param displayName the name in the requested locale, falling back to
 *                    {@code name}. Never null, so a missing translation renders
 *                    the Serbian name rather than a blank cell.
 * @param nameEn      the English translation, or null when none exists. Kept
 *                    separate from {@code displayName} so an administration
 *                    screen can distinguish "not translated yet" from
 *                    "translated", which {@code displayName} alone cannot say.
 */
public record WorkCodeCategoryDto(
        Long id,
        String no,
        String name,
        String displayName,
        String nameEn,
        Double normMultiplier,
        String note,
        BigDecimal hourlyRate,
        Boolean fixedHourlyRate,
        Boolean affectsMealAllowance,
        Integer displayOrder,
        Boolean baseCategory,
        /** May this be an employee's default work category. */
        Boolean basicWorkOperation,
        Boolean allowsParallelWork,
        /**
         * WORK, ABSENCE or SICK_LEAVE — what KIND of time the category stands
         * for.
         *
         * <p>Sent because the shift workspace has to tell time worked from time
         * nobody was there: it measures efficiency over the day's rows, and the
         * recalculation excludes absences from that (see
         * {@code DailyRecalcService#isAbsenceRow}). Without this the client had
         * no way to make the same distinction, and a whole day of NO reported
         * itself as 100 % efficiency.
         *
         * <p>Costs nothing: the column is already on the row being mapped, and
         * the list is fetched once and cached.
         */
        String type,
        /**
         * STANDARD | INJURY | EXTENDED for sick-leave categories taking part in
         * the thirty-day rule; null otherwise. The period-entry screen uses it
         * to warn when EXTENDED is chosen without thirty continuous days of
         * STANDARD behind it.
         */
        String sickLeaveKind,
        /**
         * TRUE for a whole-day absence (GO, bolovanje, NO, ND). The calendar
         * draws such a day as its category alone, without shift times.
         */
        Boolean isFullDay,
        /**
         * The swatch this category is drawn with on the karton's shift timeline
         * — a CSS hex, or null for "not chosen" (the client then derives a
         * stable colour from {@code no}). Cosmetic; nothing calculates on it.
         */
        String color,
        /** How the timeline bar is filled: NONE | CHECKER | STRIPES. */
        String pattern,
        /** Colour of the pattern's texture, or null for the default overlay. */
        String patternColor
) {
}
