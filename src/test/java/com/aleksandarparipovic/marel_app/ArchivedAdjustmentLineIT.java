package com.aleksandarparipovic.marel_app;

import com.aleksandarparipovic.marel_app.payroll_adjustment.PayrollAdjustment;
import com.aleksandarparipovic.marel_app.payroll_adjustment.PayrollAdjustmentRepository;
import com.aleksandarparipovic.marel_app.payroll_run_item.PayrollRunItem;
import com.aleksandarparipovic.marel_app.payroll_run_item.PayrollRunItemRepository;
import com.aleksandarparipovic.marel_app.payroll_run_item.PayrollRunItemService;
import com.aleksandarparipovic.marel_app.support.AbstractIntegrationTest;
import com.aleksandarparipovic.marel_app.support.PayrollScenarioFixture;
import com.aleksandarparipovic.marel_app.common.ConflictException;
import com.aleksandarparipovic.marel_app.payroll_field_access.PayrollFieldAccessService;
import com.aleksandarparipovic.marel_app.payroll_run_item.dto.PayrollAdjustmentDetailDto;
import com.aleksandarparipovic.marel_app.payroll_run_item.dto.PayrollRunItemDetailResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Removing a line from a payroll is an ARCHIVE (owner's call, 2026-10-09):
 * any line may go — system or hand-made — and once gone it reaches no total,
 * no PDF and no calculator, while the row itself stays on record. The screen
 * still shows it, struck through, and it can always be put back (2026-12-29).
 *
 * <p>The mechanism under test is the repository seam: every per-item read
 * excludes archived rows, while the init's existence check and the partial
 * unique index still see them — so nothing recreates a removed line, and the
 * calculators' {@code ifPresent} writes find nothing to write to.
 */
@Transactional
class ArchivedAdjustmentLineIT extends AbstractIntegrationTest {

    @Autowired private PayrollRunItemService payrollRunItemService;
    @Autowired private PayrollRunItemRepository itemRepository;
    @Autowired private PayrollAdjustmentRepository adjustmentRepository;
    @Autowired private PayrollScenarioFixture fixture;
    @Autowired private PayrollFieldAccessService fieldAccessService;

    @AfterEach
    void signOut() {
        SecurityContextHolder.clearContext();
    }

    private static void signedInAs(String role) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                "u", "p", List.of(new SimpleGrantedAuthority("ROLE_" + role))));
    }

    private static List<PayrollAdjustmentDetailDto> shown(PayrollRunItemDetailResponse detail) {
        return detail.getAdjustments().stream().flatMap(s -> s.getAdjustments().stream()).toList();
    }

    private static PayrollAdjustmentDetailDto line(List<PayrollAdjustmentDetailDto> lines, String code) {
        return lines.stream().filter(l -> code.equals(l.getCategoryCode())).findFirst().orElseThrow();
    }

    @Test
    @DisplayName("an archived settlement line leaves the payout, the detail response and the section list")
    void archivedSettlementLineLeavesEverything() {
        var scenario = fixture.scenario().build();
        Long itemId = scenario.item().getId();
        fixture.adjustmentAmount(scenario, "PAID_PART_1", "10000.00");

        PayrollRunItem item = itemRepository.findById(itemId).orElseThrow();
        payrollRunItemService.recalculateSummaryTotals(item);
        BigDecimal paidBefore = item.getPreviouslyPaidAmount();
        assertThat(paidBefore).isGreaterThanOrEqualTo(new BigDecimal("10000.00"));

        payrollRunItemService.archiveAdjustmentLine(itemId, scenario.adjustment("PAID_PART_1").getId());

        PayrollRunItem after = itemRepository.findById(itemId).orElseThrow();
        assertThat(after.getPreviouslyPaidAmount())
                .isEqualByComparingTo(paidBefore.subtract(new BigDecimal("10000.00")));

        // Off the screen and the PDF: the detail response — the one document both
        // render from, and the one the lock freezes — no longer carries the line.
        boolean stillListed = payrollRunItemService.getDetails(scenario.monthlyReport().getId())
                .getAdjustments().stream()
                .flatMap(s -> s.getAdjustments().stream())
                .anyMatch(l -> "PAID_PART_1".equals(l.getCategoryCode()));
        assertThat(stillListed).isFalse();

        // And off the section reads the reorder and the custom-add bottom use.
        assertThat(adjustmentRepository.findByItemIdAndSectionCode(itemId, "SETTLEMENTS"))
                .noneMatch(a -> "PAID_PART_1".equals(a.getPayrollAdjustmentCategory().getCode()));
    }

    @Test
    @DisplayName("an archived earnings line leaves the pay, and the calculators can no longer reach it")
    void archivedEarningsLineLeavesThePayAndTheCalculators() {
        var scenario = fixture.scenario().build();
        Long itemId = scenario.item().getId();
        fixture.adjustmentAmount(scenario, "OTHER", "2000.00");

        PayrollRunItem item = itemRepository.findById(itemId).orElseThrow();
        payrollRunItemService.recalculateSummaryTotals(item);
        BigDecimal earningsBefore = item.getTotalNetEarnings();

        payrollRunItemService.archiveAdjustmentLine(itemId, scenario.adjustment("OTHER").getId());

        PayrollRunItem after = itemRepository.findById(itemId).orElseThrow();
        assertThat(after.getTotalNetEarnings())
                .isEqualByComparingTo(earningsBefore.subtract(new BigDecimal("2000.00")));

        // THE calculator seam: every automatic write goes through this lookup's
        // ifPresent — empty means no calculator can ever touch the line again.
        assertThat(adjustmentRepository.findByItemIdAndCategoryCode(itemId, "OTHER")).isEmpty();
    }

    @Test
    @DisplayName("a recalculation does not resurrect an archived line, not even one it rewrites every run")
    void recalculationDoesNotResurrectAnArchivedLine() {
        var scenario = fixture.scenario().build();
        Long itemId = scenario.item().getId();

        // PAID_PREVIOUS_PERIOD is the hardest case: writeDerivedSettlementLines
        // actively syncs it on EVERY recalculation.
        payrollRunItemService.archiveAdjustmentLine(itemId, scenario.adjustment("PAID_PREVIOUS_PERIOD").getId());

        PayrollRunItem item = itemRepository.findById(itemId).orElseThrow();
        payrollRunItemService.recalculateSummaryTotals(item);

        PayrollAdjustment stillArchived = adjustmentRepository
                .findByIdWithCategory(scenario.adjustment("PAID_PREVIOUS_PERIOD").getId()).orElseThrow();
        assertThat(stillArchived.getArchivedAt()).isNotNull();
        assertThat(adjustmentRepository.findByItemIdAndCategoryCode(itemId, "PAID_PREVIOUS_PERIOD")).isEmpty();
    }

    @Test
    @DisplayName("a hand-made line archives the same way, keeping its figures on record")
    void customLineArchivesTheSameWay() {
        var scenario = fixture.scenario().build();
        Long itemId = scenario.item().getId();

        var req = new com.aleksandarparipovic.marel_app.payroll_run_item.dto.CustomAdjustmentCreateRequest();
        req.setDisplayName("Akontacija");
        req.setAmount(new BigDecimal("1500.00"));
        payrollRunItemService.addCustomSettlementLine(itemId, req);

        PayrollAdjustment custom = adjustmentRepository.findByItemIdAndSectionCode(itemId, "SETTLEMENTS").stream()
                .filter(a -> Boolean.TRUE.equals(a.getIsCustom()))
                .findFirst().orElseThrow();

        payrollRunItemService.archiveAdjustmentLine(itemId, custom.getId());

        // Not deleted: the figures and the trail stay, only the payroll forgets it.
        PayrollAdjustment kept = adjustmentRepository.findByIdWithCategory(custom.getId()).orElseThrow();
        assertThat(kept.getArchivedAt()).isNotNull();
        assertThat(kept.getAmount()).isEqualByComparingTo("1500.00");
        assertThat(adjustmentRepository.findByItemIdAndSectionCode(itemId, "SETTLEMENTS"))
                .noneMatch(a -> Boolean.TRUE.equals(a.getIsCustom()));
    }

    @Test
    @DisplayName("a removed line is still shown, apart from the ones that count, and comes back whole")
    void removedLineIsShownAndComesBack() {
        var scenario = fixture.scenario().build();
        Long itemId = scenario.item().getId();
        Long reportId = scenario.monthlyReport().getId();
        Long lineId = scenario.adjustment("PAID_PART_1").getId();
        fixture.adjustmentAmount(scenario, "PAID_PART_1", "10000.00");
        payrollRunItemService.recalculateSummaryTotals(itemRepository.findById(itemId).orElseThrow());
        BigDecimal paidBefore = itemRepository.findById(itemId).orElseThrow().getPreviouslyPaidAmount();

        payrollRunItemService.archiveAdjustmentLine(itemId, lineId);

        var removed = payrollRunItemService.getDetails(reportId);
        assertThat(shown(removed)).noneMatch(l -> lineId.equals(l.getId()));
        assertThat(removed.getRemovedAdjustments()).singleElement().satisfies(l -> {
            assertThat(l.getId()).isEqualTo(lineId);
            assertThat(l.getAmount()).isEqualByComparingTo("10000.00");
            assertThat(l.getSectionCode()).isEqualTo("SETTLEMENTS");
        });

        payrollRunItemService.restoreAdjustmentLine(itemId, lineId);

        var back = payrollRunItemService.getDetails(reportId);
        assertThat(back.getRemovedAdjustments()).isEmpty();
        assertThat(line(shown(back), "PAID_PART_1").getAmount()).isEqualByComparingTo("10000.00");
        assertThat(itemRepository.findById(itemId).orElseThrow().getPreviouslyPaidAmount())
                .isEqualByComparingTo(paidBefore);
    }

    @Test
    @DisplayName("a calculated line comes back at what it is worth now, not at what it was when it left")
    void calculatedLineCatchesUpOnTheWayBack() {
        var scenario = fixture.scenario().build();
        Long itemId = scenario.item().getId();
        Long reportId = scenario.monthlyReport().getId();
        // Recalculated once, so both sides of the comparison are the rules' own.
        payrollRunItemService.archiveAdjustmentLine(itemId, scenario.adjustment("MEAL_ALLOWANCE").getId());
        payrollRunItemService.restoreAdjustmentLine(itemId, scenario.adjustment("MEAL_ALLOWANCE").getId());
        BigDecimal byTheRules = line(shown(payrollRunItemService.getDetails(reportId)), "MEAL_ALLOWANCE").getAmount();
        BigDecimal earnings = itemRepository.findById(itemId).orElseThrow().getTotalNetEarnings();

        payrollRunItemService.archiveAdjustmentLine(itemId, scenario.adjustment("MEAL_ALLOWANCE").getId());
        PayrollAdjustment stale = adjustmentRepository
                .findByIdWithCategory(scenario.adjustment("MEAL_ALLOWANCE").getId()).orElseThrow();
        stale.setAmount(new BigDecimal("77777.00"));
        stale.setSystemAmount(new BigDecimal("77777.00"));
        adjustmentRepository.saveAndFlush(stale);

        payrollRunItemService.restoreAdjustmentLine(itemId, stale.getId());

        assertThat(line(shown(payrollRunItemService.getDetails(reportId)), "MEAL_ALLOWANCE").getAmount())
                .isEqualByComparingTo(byTheRules);
        assertThat(itemRepository.findById(itemId).orElseThrow().getTotalNetEarnings())
                .isEqualByComparingTo(earnings);
    }

    @Test
    @DisplayName("a supervisor removes and restores only the lines the access page lets them change")
    void supervisorTouchesOnlyTheirOwnLines() {
        var scenario = fixture.scenario().build();
        Long itemId = scenario.item().getId();
        Long reportId = scenario.monthlyReport().getId();
        Long theirs = scenario.adjustment("PAID_PART_1").getId();
        Long notTheirs = scenario.adjustment("OTHER").getId();

        signedInAs("developer");
        fieldAccessService.set("PAID_PART_1", "supervisor", true, true);
        fieldAccessService.set("OTHER", "supervisor", true, false);

        signedInAs("supervisor");
        var lines = shown(payrollRunItemService.getDetails(reportId, null));
        assertThat(line(lines, "PAID_PART_1").isEditableByReader()).isTrue();
        assertThat(line(lines, "OTHER").isEditableByReader()).isFalse();

        payrollRunItemService.archiveAdjustmentLine(itemId, theirs);
        payrollRunItemService.restoreAdjustmentLine(itemId, theirs);
        assertThat(adjustmentRepository.findByIdWithCategory(theirs).orElseThrow().getArchivedAt()).isNull();

        assertThatThrownBy(() -> payrollRunItemService.archiveAdjustmentLine(itemId, notTheirs))
                .isInstanceOf(ConflictException.class).hasMessageContaining("Nemate pravo");

        signedInAs("developer");
        payrollRunItemService.archiveAdjustmentLine(itemId, notTheirs);

        signedInAs("supervisor");
        assertThatThrownBy(() -> payrollRunItemService.restoreAdjustmentLine(itemId, notTheirs))
                .isInstanceOf(ConflictException.class).hasMessageContaining("Nemate pravo");
        // Shown to them struck through all the same, with nothing to press.
        assertThat(line(payrollRunItemService.getDetails(reportId, null).getRemovedAdjustments(), "OTHER")
                .isEditableByReader()).isFalse();
    }

    @Test
    @DisplayName("a finished payroll gives nothing back")
    void closedPayrollRestoresNothing() {
        var scenario = fixture.scenario().build();
        Long itemId = scenario.item().getId();
        Long lineId = scenario.adjustment("OTHER").getId();
        payrollRunItemService.archiveAdjustmentLine(itemId, lineId);

        PayrollRunItem item = itemRepository.findById(itemId).orElseThrow();
        item.setStatus("LOCKED");
        itemRepository.saveAndFlush(item);

        assertThatThrownBy(() -> payrollRunItemService.restoreAdjustmentLine(itemId, lineId))
                .isInstanceOf(ConflictException.class).hasMessageContaining("zaključan");
    }
}
