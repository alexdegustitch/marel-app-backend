package com.aleksandarparipovic.marel_app.payroll_run_item.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/**
 * One handed-over obračun on the director's "Predati obračuni" list.
 *
 * <p>Served only to holders of PAYROLL_LOCK, so the amounts travel unmasked.
 * {@code sentNote} is filled when the payroll was sent alone — the reason the
 * sender owed for it; a month sent whole carries none.
 *
 * <p>The worker's name arrives both whole and split, and with the day they
 * started: the list sorts by first name, by surname and by seniority, and the
 * ORDER BY needs a column of its own for each. {@code reportYear} /
 * {@code reportMonth} say which month the row belongs to — they matter when
 * the reader opens a whole year at once.
 */
public interface SentPayrollRow {
    Long getId();
    Long getEmployeeId();
    String getEmployeeName();
    String getFirstName();
    String getLastName();
    String getEmployeeNo();
    LocalDate getEmploymentStartDate();
    Integer getReportYear();
    Integer getReportMonth();
    Long getMonthlyReportId();
    Instant getApprovedAt();
    Instant getSentAt();
    String getSentByName();
    String getSentNote();
    BigDecimal getNetPayableAmount();
    BigDecimal getTotalNetEarnings();
}
