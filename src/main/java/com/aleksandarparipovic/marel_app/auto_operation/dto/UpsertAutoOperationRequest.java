package com.aleksandarparipovic.marel_app.auto_operation.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalTime;

/** The šifarnik's create/edit of a default. */
@Getter
@Setter
public class UpsertAutoOperationRequest {

    @NotNull
    @Positive
    private Long operationId;

    /** NULL = the rule holds in every shift. */
    @Positive
    private Long shiftId;

    /** FULL_SHIFT / SHIFT_END / SHIFT_START / FIXED — a default must say when. */
    @NotBlank
    private String coverage;

    private Integer durationMin;

    private LocalTime startTime;

    private LocalTime endTime;

    private String note;
}
