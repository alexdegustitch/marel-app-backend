package com.aleksandarparipovic.marel_app.payroll_run.dto;

import java.math.BigDecimal;
import java.time.Instant;

public interface PayrollRunInfoDto {
    Long getId();
    Long getEmployeeId();
    String getEmployeeName();
    String getEmployeeNo();
    String getEmployeeDepartment();
    String getStatus();
    BigDecimal getTotalNetEarnings();
    BigDecimal getNetPayableAmount();
    Long getMonthlyReportId();
    Instant getUpdatedAt();

    /**
     * V101 — the employee's profile photo (best first, as the employee list
     * picks it), null when there is none. Not payroll data: it is shown to
     * every reader of the list, the masked one included.
     */
    Long getPhotoFileId();
}


