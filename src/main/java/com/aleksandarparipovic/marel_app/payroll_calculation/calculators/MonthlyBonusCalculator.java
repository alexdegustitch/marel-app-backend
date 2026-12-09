package com.aleksandarparipovic.marel_app.payroll_calculation.calculators;

import com.aleksandarparipovic.marel_app.bonus.BonusCategoryAmountPeriodRepository;
import com.aleksandarparipovic.marel_app.bonus_eligibility_rules.BonusEligibilityRule;
import com.aleksandarparipovic.marel_app.bonus_eligibility_rules.BonusEligibilityRuleRepository;
import com.aleksandarparipovic.marel_app.bonus_min_hours_rules.BonusMinHoursRuleRepository;
import com.aleksandarparipovic.marel_app.employee_bonus.EmployeeBonus;
import com.aleksandarparipovic.marel_app.employee_bonus.EmployeeBonusRepository;
import com.aleksandarparipovic.marel_app.payroll_calculation.CalculationKeys;
import com.aleksandarparipovic.marel_app.payroll_calculation.ComponentContext;
import com.aleksandarparipovic.marel_app.payroll_calculation.ComponentResult;
import com.aleksandarparipovic.marel_app.payroll_calculation.PayrollComponentCalculator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The monthly bonus: a personal base, earned or not, plus an hours tier.
 *
 * <p>Two independent parts, which is why one number could never express it:
 *
 * <ol>
 *   <li><b>The base.</b> Each employee belongs to a bonus category
 *       ({@code employees_bonus_history} → {@code bonus_categories}), and that
 *       category carries an amount. It is paid ONLY if the employee worked at
 *       least {@code bonus_min_hours_rules.min_num_hours} for the month. Below
 *       that threshold the base is nothing at all — not a proportion of it.</li>
 *   <li><b>The tier.</b> {@code bonus_eligibility_rules} holds several thresholds
 *       per month; the highest one the employee reached adds its
 *       {@code bonus_value} on top.</li>
 * </ol>
 *
 * <p>Both parts are month-specific: the rules are keyed by {@code period}, so a
 * month with no rule row pays no bonus rather than falling back to another
 * month's numbers.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class MonthlyBonusCalculator implements PayrollComponentCalculator {

    private static final BigDecimal MINUTES_PER_HOUR = BigDecimal.valueOf(60);

    private final EmployeeBonusRepository employeeBonusRepository;
    private final BonusMinHoursRuleRepository minHoursRuleRepository;
    private final BonusEligibilityRuleRepository eligibilityRuleRepository;
    private final BonusCategoryAmountPeriodRepository amountPeriodRepository;

    private static int safe(Integer value) {
        return value == null ? 0 : value;
    }

    /** The employee's own bonus-category amount, granted whole or not at all. */
    public static final String INPUT_BASE_BONUS = "baseBonus";
    /** The hours tier from bonus_eligibility_rules — what the payslip calls the correction. */
    public static final String INPUT_TIER_BONUS = "tierBonus";

    @Override
    public String calculationKey() {
        return CalculationKeys.MONTHLY_BONUS_FROM_RULES;
    }

    @Override
    public ComponentResult calculate(ComponentContext ctx) {
        if (ctx.employeeId() == null) {
            return ComponentResult.zero("NO_EMPLOYEE");
        }

        /*
         * "How many hours did they work" — the minutes of categories that COUNT
         * for this bonus, plus whatever was corrected by hand.
         *
         * WHICH CATEGORIES COUNT is now the category's own answer
         * (affects_monthly_bonus), summed onto the month by MonthlyRecalcService.
         * It used to be total_payroll_minutes, which is total_work_minutes plus
         * corrections — so the rule was "everything of type WORK", decided in
         * Java and unchangeable without a release. The flag was backfilled from
         * exactly that condition, so no month's answer moved when it took over.
         *
         * THE CORRECTIONS STILL COUNT, and that is not incidental. Reading the
         * measured hours alone was the earlier bug: an administrator who added a
         * forgotten shift saw the hours go up on screen and the bonus stay where
         * it was. Whether somebody earned the bonus has to be decided on the
         * hours they are actually paid for, and a correction is one of them.
         * PayrollRunItemService sets manual_adjusted_minutes before this runs.
         */
        int bonusMinutes = safe(ctx.monthlyReport() == null
                        ? null : ctx.monthlyReport().getMonthlyBonusEligibleMinutes())
                + safe(ctx.item().getManualAdjustedMinutes());
        BigDecimal hoursWorked = BigDecimal.valueOf(bonusMinutes)
                .divide(MINUTES_PER_HOUR, 4, RoundingMode.HALF_UP);

        Map<String, Object> inputs = new LinkedHashMap<>();
        inputs.put("hoursWorked", hoursWorked);
        inputs.put("hoursSource", "monthly_bonus_eligible_minutes + manual_adjusted_minutes");
        inputs.put("period", ctx.periodStart().toString());

        /*
         * NO CATEGORY, NO BONUS AT ALL — neither the base nor the hours tier
         * (owner's rule, 2026-12-09). A scheme that allows the bonus only says the
         * worker CAN earn one; the category is what grants it. Without one the
         * tier is withheld too, even though its amount does not depend on the
         * category.
         */
        var employeeBonus = employeeBonusRepository
                .findInForce(ctx.employeeId(), ctx.periodStart())
                .orElse(null);
        if (employeeBonus == null || employeeBonus.getBonusCategory() == null) {
            inputs.put("baseBonusReason", "NO_BONUS_CATEGORY_FOR_EMPLOYEE");
            inputs.put("tierBonusReason", "NO_BONUS_CATEGORY_FOR_EMPLOYEE");
            inputs.put("reason", "NO_BONUS_CATEGORY_FOR_EMPLOYEE");
            return ComponentResult.amount(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP), inputs);
        }

        BigDecimal base = baseBonus(ctx, employeeBonus, hoursWorked, inputs);
        BigDecimal tier = tierBonus(ctx, hoursWorked, inputs);

        BigDecimal total = base.add(tier).setScale(2, RoundingMode.HALF_UP);
        if (total.compareTo(BigDecimal.ZERO) == 0) {
            inputs.put("reason", "NO_BONUS_EARNED");
        }
        return ComponentResult.amount(total, inputs);
    }

    /**
     * The employee's own category amount, all of it or none of it.
     *
     * <p>A threshold, not a proportion: somebody an hour short of the minimum earns
     * nothing rather than almost all of it.
     */
    private BigDecimal baseBonus(ComponentContext ctx, EmployeeBonus employeeBonus,
                                 BigDecimal hoursWorked, Map<String, Object> inputs) {
        var minHoursRule = minHoursRuleRepository
                .findByPeriodAndArchivedAtIsNull(ctx.periodStart())
                .orElse(null);
        if (minHoursRule == null) {
            // No rule for the month means the base was never configured for it.
            // Paying it anyway would apply a threshold nobody set.
            inputs.put("baseBonusReason", "NO_MIN_HOURS_RULE_FOR_PERIOD");
            return BigDecimal.ZERO;
        }
        /*
         * The EFFECTIVE minimum — the manual one when a person set it, the calendar's
         * otherwise. Derived by the database, so this cannot accidentally apply the
         * calendar's number to a month somebody deliberately overrode.
         *
         * Both are recorded on the item: the threshold applied, and whether it was a decision
         * or the calendar. A payslip questioned a year from now can then answer for itself,
         * regardless of what the rule says by then.
         */
        int minHoursRequired = minHoursRule.getEffectiveMinNumHours();
        inputs.put("minHoursRequired", minHoursRequired);
        inputs.put("minHoursSource", minHoursRule.getManualMinNumHours() != null ? "MANUAL" : "CALENDAR");

        if (hoursWorked.compareTo(BigDecimal.valueOf(minHoursRequired)) < 0) {
            inputs.put("baseBonusReason", "BELOW_MINIMUM_HOURS");
            return BigDecimal.ZERO;
        }

        /*
         * THE AMOUNT IN FORCE ON THE PAYROLL MONTH, not the amount right now
         * (V69). Editing a category's amount versions these periods, so a
         * recalculation of an older, unlocked month keeps paying what the
         * month was worth when it was worked. The category's own column is
         * only the fallback for a period that predates the V69 seed.
         */
        var amountPeriod = amountPeriodRepository
                .findInForce(employeeBonus.getBonusCategory().getId(), ctx.periodStart())
                .orElse(null);
        BigDecimal amount = amountPeriod != null
                ? amountPeriod.getAmount()
                : employeeBonus.getBonusCategory().getBonusAmount();
        inputs.put("bonusCategory", employeeBonus.getBonusCategory().getCategoryNo());
        inputs.put("baseBonusAmountSource", amountPeriod != null
                ? "AMOUNT_PERIOD_FROM_" + amountPeriod.getValidFrom()
                : "CATEGORY_FALLBACK");
        inputs.put(INPUT_BASE_BONUS, amount);
        return amount != null ? amount : BigDecimal.ZERO;
    }

    /** The highest hours threshold the employee reached this month. */
    private BigDecimal tierBonus(ComponentContext ctx, BigDecimal hoursWorked,
                                 Map<String, Object> inputs) {
        List<BonusEligibilityRule> rules = eligibilityRuleRepository
                .findByPeriodAndArchivedAtIsNullOrderByMinNumHoursAsc(ctx.periodStart());

        // saturday_count is the TIER ORDINAL, not a second dimension to match on.
        // BonusCalendarSyncService derives each tier from the work calendar:
        // min_num_hours = (workdays + ordinal) * 8, and is_active = false where the
        // month does not actually have that many working Saturdays. So the rules
        // already are the ladder, and the only thing left to do is find the highest
        // rung this employee reached.
        //
        // is_active carries the whole Saturday question. Filtering on it is what
        // stops a five-Saturday tier paying out in a month with four.
        List<BonusEligibilityRule> reached = rules.stream()
                .filter(r -> Boolean.TRUE.equals(r.getIsActive()))
                .filter(r -> r.getMinNumHours() != null)
                .filter(r -> hoursWorked.compareTo(BigDecimal.valueOf(r.getMinNumHours())) >= 0)
                .toList();

        BonusEligibilityRule best = reached.stream()
                .max(Comparator.comparingInt(BonusEligibilityRule::getMinNumHours))
                .orElse(null);

        if (best == null || best.getBonusValue() == null) {
            inputs.put("tierBonusReason", rules.isEmpty()
                    ? "NO_ELIGIBILITY_RULES_FOR_PERIOD" : "NO_TIER_REACHED");
            return BigDecimal.ZERO;
        }

        inputs.put("tierMinHours", best.getMinNumHours());
        inputs.put("tierSaturdayOrdinal", best.getSaturdayCount());
        inputs.put(INPUT_TIER_BONUS, best.getBonusValue());
        return best.getBonusValue();
    }
}
