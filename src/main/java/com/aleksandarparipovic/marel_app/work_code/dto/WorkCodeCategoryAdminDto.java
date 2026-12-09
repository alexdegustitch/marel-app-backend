package com.aleksandarparipovic.marel_app.work_code.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * One VERSION of a work-code category, as the šifarnik administration screen
 * sees it — every column the edit form writes, plus what the row's mappings say
 * about it.
 *
 * @param hasWeekendBonusPair   an OPEN {@code WEEKEND_BONUS} mapping hangs off
 *                              this version — the "B" pair stands.
 * @param hasNightShiftBonusPair the same for {@code NIGHT_SHIFT_BONUS} and the
 *                              "3" pair.
 * @param derivedFromCategoryId when this row IS such a pair: the base version it
 *                              belongs to. A derived row is edited through its
 *                              base, never directly.
 * @param weekendPairNo         the open weekend pair's code (JB), or null.
 * @param weekendPairMultiplier that pair's OWN coefficient — the bonus.
 * @param nightPairNo           the open night pair's code (for J it is D, not
 *                              "J3" — seeded pairs keep their Excel codes).
 * @param nightPairMultiplier   that pair's own coefficient.
 * @param current               whether this version governs today.
 * @param editable              whether the edit form may open this row: the
 *                              open-ended version of a chain that is not a
 *                              derived pair.
 */
public record WorkCodeCategoryAdminDto(
        Long id,
        String no,
        String name,
        String nameEn,
        String type,
        Double normMultiplier,
        LocalDate validFrom,
        LocalDate validUntil,
        Boolean isPaid,
        Boolean affectsNorm,
        String note,
        BigDecimal hourlyRate,
        Boolean fixedHourlyRate,
        Boolean affectsMealAllowance,
        Boolean basicWorkOperation,
        Boolean affectsWeekendBonus,
        Boolean affectsMonthlyBonus,
        Boolean isFullDay,
        String color,
        String pattern,
        String patternColor,
        Integer displayOrder,
        boolean hasWeekendBonusPair,
        boolean hasNightShiftBonusPair,
        Long derivedFromCategoryId,
        String derivedFromCategoryNo,
        boolean current,
        boolean editable,
        String weekendPairNo,
        Double weekendPairMultiplier,
        String nightPairNo,
        Double nightPairMultiplier
) {
}
