package com.aleksandarparipovic.marel_app.payroll_run_item.dto;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

import java.util.List;

@Getter
@RequiredArgsConstructor
public class PayrollRunItemDetailResponse {
    private final PayrollRunItemResponse summary;
    private final List<PayrollRunItemCategoryDetailDto> categories;
    private final List<PayrollAdjustmentSectionDto> adjustments;
    private final PayrollRunItemPermissionsDto permissions;

    /**
     * The locale the display names in this response were actually resolved in —
     * the {@code ?locale=} override, else the employee's {@code preferred_locale},
     * else {@link com.aleksandarparipovic.marel_app.common.i18n.AppLocales#DEFAULT}.
     *
     * <p><b>A document renderer must pick its own static labels by THIS value, not
     * by what the user selected.</b> The two differ whenever the request asks for a
     * locale the backend does not ship. Choosing labels by the request while the
     * names came back in another language produces a payslip in two languages;
     * following this field makes that unreachable, because the whole document falls
     * back together.
     */
    private final String resolvedLocale;

    /**
     * Whether this response is missing something the payroll actually contains.
     *
     * <p>True when per-line access dropped a line or withheld a headline figure.
     * The totals on such a response are still correct arithmetic — the same
     * expression with fewer terms — but they are not the payroll's totals, and
     * the screen has to say so next to every one of them rather than let
     * somebody quote a figure as the amount payable.
     *
     * <p>False, not absent, for payroll's own roles: they see everything.
     */
    private final boolean partialView;

    /**
     * Whether the month has worked minutes but no hourly rate in force, so it
     * prices those minutes at zero.
     *
     * <p>Not a masking flag like {@link #partialView}: this says the payroll is
     * missing an INPUT, not that the reader is missing a figure. It is what turns
     * a silent zero on the payslip into something the screen can point at — "no
     * rate; enter one effective from the employee's start date" — rather than a
     * plausible-looking total nobody questions.
     */
    private final boolean missingHourlyRate;

    /**
     * The employee's FINISHED (LOCKED) payroll months from the five before
     * this one, oldest first, each with its applied ocena or null — the
     * payslip draws a fixed six-month chart beside the director's note, with
     * the current month's own mark (on the summary) as the last column. A
     * month missing from the list had no finished obračun, and the chart
     * leaves its slot blank.
     *
     * <p>Empty, not absent, when there is no history; a handover snapshot
     * written before the field existed simply has none, and the client reads
     * it with a fallback.
     */
    private final List<PayrollMarkHistoryDto> markHistory;

    /**
     * Lines somebody took off this payroll, still with the figures they had.
     *
     * <p>APART from {@link #adjustments} on purpose. Everything that adds up,
     * prints or looks a line up by code reads that list, so a removed line in it
     * would have to be remembered and skipped in every one of those places; here
     * it can only be shown, struck through, with the way back beside it.
     */
    private final List<PayrollAdjustmentDetailDto> removedAdjustments;
}

