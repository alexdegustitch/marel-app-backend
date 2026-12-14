package com.aleksandarparipovic.marel_app.compensation_scheme;

import com.aleksandarparipovic.marel_app.payroll_adjustment_category.PayrollAdjustmentCategorySchemeRule;
import com.aleksandarparipovic.marel_app.payroll_adjustment_category.PayrollAdjustmentCategorySchemeRuleRepository;
import com.aleksandarparipovic.marel_app.work_category_resolution.EffectiveComponentConfig;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;

/**
 * Whether a scheme pays the MONTHLY bonus — the base from the bonus category plus
 * the hours tier.
 *
 * <p><b>The answer is the scheme's MONTHLY_BONUS line in
 * {@code payroll_adjustment_category_scheme_rules}</b>, the same matrix that
 * already decides meal allowance and transport (§7a of the compensation-schemes
 * business rules). It is NOT {@code allows_performance_bonus}: that flag is the
 * bonus paid on top of each worked category, a different payment. The two used to
 * be read as one, which is why no foreign worker could be given a monthly bonus
 * without also being given the performance bonus (owner, 2026-12-14).
 *
 * <ul>
 *   <li>no rule — paid (the matrix defaults to ALLOW, §7a);</li>
 *   <li>{@code is_allowed = false} — the line does not exist;</li>
 *   <li>{@code calculation_mode = ZERO} — the line exists and is always nothing
 *       (commercial staff).</li>
 * </ul>
 *
 * <p>A scheme that pays it only says the worker CAN earn it. The bonus category on
 * the employee is what grants it (2026-12-09).
 */
@Component
@RequiredArgsConstructor
public class MonthlyBonusPolicy {

    /** The adjustment category code of the monthly bonus line. */
    public static final String MONTHLY_BONUS_CODE = "MONTHLY_BONUS";

    private final PayrollAdjustmentCategorySchemeRuleRepository ruleRepository;

    /** Whether {@code scheme} pays the monthly bonus on {@code date}. */
    @Transactional(readOnly = true)
    public boolean paysMonthlyBonus(Long schemeId, LocalDate date) {
        if (schemeId == null) {
            return true;
        }
        return ruleRepository.findInForceForSchemeBetween(schemeId, date, date).stream()
                .filter(r -> MONTHLY_BONUS_CODE.equals(r.getPayrollAdjustmentCategory().getCode()))
                .findFirst()
                .map(MonthlyBonusPolicy::pays)
                .orElse(true);
    }

    private static boolean pays(PayrollAdjustmentCategorySchemeRule rule) {
        return Boolean.TRUE.equals(rule.getIsAllowed())
                && !EffectiveComponentConfig.MODE_ZERO.equals(rule.getCalculationMode());
    }
}
