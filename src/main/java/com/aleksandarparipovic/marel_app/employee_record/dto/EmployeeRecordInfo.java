package com.aleksandarparipovic.marel_app.employee_record.dto;

import java.math.BigDecimal;
import java.time.Instant;

public interface EmployeeRecordInfo {
    Long getId();

    String getEmployeeName();

    Long getEmployeeId();

    String getEmployeeNo();

    Boolean getEmployeeForeigner();

    String getEmployeeSchemeCode();

    String getEmployeeDepartment();

    String getEmployeeBonus();

    Instant getUpdateTime();

    Integer getTotalShiftMinutes();

    /** "Priznati sati" u minutima — ponderisani norma-minuti mesečnog izveštaja. */
    BigDecimal getTotalWeightedNormMinutes();

    BigDecimal getApprovedPerformanceRate();

    /** When the karton was withdrawn, or null while it is live. See V73. */
    Instant getArchivedAt();

    /**
     * V101 — the worker's profile photo (best first, as the employee list picks
     * it), null when there is none; the month list shows it instead of initials.
     */
    Long getPhotoFileId();
}
