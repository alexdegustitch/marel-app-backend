package com.aleksandarparipovic.marel_app;

import com.aleksandarparipovic.marel_app.bonus_calendar_sync.BonusCalendarSyncService;
import com.aleksandarparipovic.marel_app.bonus_eligibility_rules.BonusEligibilityRule;
import com.aleksandarparipovic.marel_app.bonus_eligibility_rules.BonusEligibilityRuleRepository;
import com.aleksandarparipovic.marel_app.bonus_eligibility_rules.BonusEligibilityRuleService;
import com.aleksandarparipovic.marel_app.bonus_eligibility_rules.dto.BonusEligibilityRuleBulkUpdateRequest;
import com.aleksandarparipovic.marel_app.bonus_eligibility_rules.dto.BonusEligibilityRulePatchItem;
import com.aleksandarparipovic.marel_app.bonus_eligibility_rules.dto.BonusEligibilityRuleResponse;
import com.aleksandarparipovic.marel_app.support.AbstractIntegrationTest;
import com.aleksandarparipovic.marel_app.work_calendar_day.WorkCalendarDay;
import com.aleksandarparipovic.marel_app.work_calendar_day.WorkCalendarDayType;
import com.aleksandarparipovic.marel_app.work_calendar_day.repository.WorkCalendarDayRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * "Kreiraj pravila" starts from the work calendar.
 *
 * <p>It used to create every tier at 0 h and counting, whatever the calendar said, and leave
 * it so until somebody happened to edit a day in that month. An amount typed in meanwhile
 * was owed to everybody, since everybody reaches 0 h.
 */
@Transactional
class BonusSaturdayTiersFromCalendarIT extends AbstractIntegrationTest {

    /** 22 weekdays and five Saturdays, far from any other fixture. */
    private static final YearMonth MONTH = YearMonth.of(2031, 5);

    @Autowired private BonusCalendarSyncService syncService;
    @Autowired private BonusEligibilityRuleService ruleService;
    @Autowired private BonusEligibilityRuleRepository ruleRepository;
    @Autowired private WorkCalendarDayRepository workCalendarDayRepository;

    @Test
    @DisplayName("new tiers get (weekdays + Saturdays) x 8 hours, and one Saturday never counts")
    void createdFromTheCalendar() {
        seedCalendar(false);

        List<BonusEligibilityRuleResponse> rules = create();

        assertThat(rules).extracting(BonusEligibilityRuleResponse::getSaturdayCount).containsExactly(1, 2, 3, 4, 5);
        assertThat(rules).extracting(BonusEligibilityRuleResponse::getMinNumHours)
                .containsExactly(0, 192, 200, 208, 216);
        assertThat(rules).extracting(BonusEligibilityRuleResponse::getIsActive)
                .containsExactly(false, true, true, true, true);
    }

    @Test
    @DisplayName("a Saturday that is a holiday takes the top tier out of the bonus")
    void aHolidaySaturdayDropsTheTopTier() {
        seedCalendar(true);

        assertThat(create()).extracting(BonusEligibilityRuleResponse::getIsActive)
                .containsExactly(false, true, true, true, false);
    }

    @Test
    @DisplayName("without a calendar the tiers wait at 0 h, and a reset says why it cannot help")
    void withoutACalendar() {
        assertThat(create()).hasSize(5)
                .extracting(BonusEligibilityRuleResponse::getMinNumHours).containsOnly(0);

        assertThatThrownBy(() -> syncService.resetEligibilityRulesToCalendar(2031, 5))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("još nije unet");
    }

    @Test
    @DisplayName("creating again keeps hand-set values; a reset returns hours and Saturdays but not amounts")
    void createKeepsAndResetReturns() {
        seedCalendar(false);
        create();
        BonusEligibilityRule third = tier(3);
        third.setMinNumHours(150);
        third.setIsActive(false);
        third.setBonusValue(new BigDecimal("6000.00"));
        third.setNote("Dogovor");
        ruleRepository.saveAndFlush(third);

        create();
        assertThat(tier(3).getMinNumHours()).isEqualTo(150);
        assertThat(tier(3).getIsActive()).isFalse();

        syncService.resetEligibilityRulesToCalendar(MONTH.getYear(), MONTH.getMonthValue());
        assertThat(tier(3).getMinNumHours()).isEqualTo(200);
        assertThat(tier(3).getIsActive()).isTrue();
        assertThat(tier(3).getBonusValue()).isEqualByComparingTo("6000");
        assertThat(tier(3).getNote()).isEqualTo("Dogovor");
    }

    @Test
    @DisplayName("what a person set outlives a calendar edit; everything else follows it")
    void handSetValuesSurviveACalendarEdit() {
        seedCalendar(false);
        create();
        // The form sends the whole row back. Tier 3: other hours. Tier 4: not counted.
        // Tier 5: only an amount, so its hours are still nobody's decision.
        save(patch(3, 190, true, "6000"), patch(4, 208, false, "9000"), patch(5, 216, true, "12500"));

        // A weekday becomes a holiday: 21 weekdays, eight hours off every tier.
        WorkCalendarDay friday = workCalendarDayRepository
                .findByCalendarDateBetweenOrderByCalendarDateAsc(MONTH.atDay(2), MONTH.atDay(2)).getFirst();
        friday.setDayType(WorkCalendarDayType.HOLIDAY);
        workCalendarDayRepository.saveAndFlush(friday);
        syncService.syncMonth(MONTH.getYear(), MONTH.getMonthValue());

        assertThat(tier(2).getMinNumHours()).as("untouched, follows").isEqualTo(184);
        assertThat(tier(3).getMinNumHours()).as("set by hand, stays").isEqualTo(190);
        assertThat(tier(4).getIsActive()).as("switched off by hand, stays off").isFalse();
        assertThat(tier(4).getMinNumHours()).as("its hours were not touched, so they follow").isEqualTo(200);
        assertThat(tier(5).getMinNumHours()).as("only the amount was set, so hours follow").isEqualTo(208);
        assertThat(tier(5).getBonusValue()).isEqualByComparingTo("12500");

        syncService.resetEligibilityRulesToCalendar(MONTH.getYear(), MONTH.getMonthValue());
        assertThat(tier(3).getMinNumHours()).isEqualTo(192);
        assertThat(tier(3).getHoursManual()).isFalse();
        assertThat(tier(4).getIsActive()).isTrue();
        assertThat(tier(4).getActiveManual()).isFalse();
    }

    private BonusEligibilityRulePatchItem patch(int saturdays, int hours, boolean active, String amount) {
        BonusEligibilityRulePatchItem item = new BonusEligibilityRulePatchItem();
        item.setId(tier(saturdays).getId());
        item.setMinNumHours(hours);
        item.setIsActive(active);
        item.setBonusValue(new BigDecimal(amount));
        return item;
    }

    private void save(BonusEligibilityRulePatchItem... items) {
        BonusEligibilityRuleBulkUpdateRequest request = new BonusEligibilityRuleBulkUpdateRequest();
        request.setYear(MONTH.getYear());
        request.setMonth(MONTH.getMonthValue());
        request.setRules(List.of(items));
        ruleService.bulkUpdate(request);
        ruleRepository.flush();
    }

    private List<BonusEligibilityRuleResponse> create() {
        return syncService.createEligibilityRules(MONTH.getYear(), MONTH.getMonthValue());
    }

    private BonusEligibilityRule tier(int saturdays) {
        return ruleRepository.findByPeriodAndArchivedAtIsNullOrderByMinNumHoursAsc(MONTH.atDay(1)).stream()
                .filter(r -> r.getSaturdayCount() == saturdays)
                .findFirst().orElseThrow();
    }

    private void seedCalendar(boolean lastSaturdayIsAHoliday) {
        for (int day = 1; day <= MONTH.lengthOfMonth(); day++) {
            LocalDate date = MONTH.atDay(day);
            DayOfWeek dow = date.getDayOfWeek();
            WorkCalendarDayType type = dow == DayOfWeek.SATURDAY || dow == DayOfWeek.SUNDAY
                    ? WorkCalendarDayType.NON_WORKING
                    : WorkCalendarDayType.WORKDAY;
            if (lastSaturdayIsAHoliday && day == 31) {
                type = WorkCalendarDayType.HOLIDAY;
            }
            workCalendarDayRepository.save(WorkCalendarDay.builder().calendarDate(date).dayType(type).build());
        }
        workCalendarDayRepository.flush();
    }
}
