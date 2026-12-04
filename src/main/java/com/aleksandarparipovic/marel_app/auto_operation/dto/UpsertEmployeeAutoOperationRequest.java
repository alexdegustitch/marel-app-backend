package com.aleksandarparipovic.marel_app.auto_operation.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalTime;

/** An assignment on the employee's page — give, or reshape, one recurrence. */
@Getter
@Setter
public class UpsertEmployeeAutoOperationRequest {

    @NotNull
    @Positive
    private Long operationId;

    /** NULL = in every shift. */
    @Positive
    private Long shiftId;

    /** NULL = inherit the šifarnik default's window. */
    private String coverage;

    private Integer durationMin;

    private LocalTime startTime;

    private LocalTime endTime;

    private String note;
}
