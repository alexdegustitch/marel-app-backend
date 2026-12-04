package com.aleksandarparipovic.marel_app.work_shift.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class WorkShiftCreateRequest {

    @NotNull
    @Positive
    private Long employeeId;

    /** ISO-8601 datetime string from the client (e.g. "2026-04-11T00:00:00.000Z"). */
    @NotBlank
    private String workDate;

    /**
     * What to do when the shift collides with one the employee already has.
     *
     * <p>Null on the first attempt: the server answers with the collision and the
     * ways out, and the client asks. TRIM shortens the new shift to stop where
     * the existing one starts; MERGE stretches the EXISTING shift over both and
     * creates nothing.
     */
    private String overlapResolution;

    /** ID of the Shift definition (shift type). */
    @NotNull
    @Positive
    private Long shiftType;

    /** Work code category id — carried along from the form. */
    @NotNull
    @Positive
    private Long workCategoryCodeId;

    @NotNull
    @Positive
    private Long supervisorId;

    /**
     * TRUE asks for the shift's pauza to be drawn right away: one log on the
     * standalone "Pauza" operation, in the window ShiftBreakResolver answers
     * for this employee, shift and date. Absent/false = no break is written.
     */
    private Boolean includeBreak;

    /**
     * The TICKED automatic operations — ids of this employee's live
     * assignments (employee_auto_operations) whose logs the form asks to be
     * drawn right away, each in the window its rule resolves to. Absent/empty
     * = none are written.
     */
    private java.util.List<Long> autoOperationAssignmentIds;
}

