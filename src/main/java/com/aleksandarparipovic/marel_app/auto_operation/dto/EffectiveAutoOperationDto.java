package com.aleksandarparipovic.marel_app.auto_operation.dto;

import com.aleksandarparipovic.marel_app.auto_operation.AutoOperationResolver;

import java.time.LocalTime;

/**
 * One tickable recurrence for the "Nova smena" form: this assignment, in this
 * CONCRETE shift (never null — every-shift rules arrive expanded), in this
 * window.
 */
public record EffectiveAutoOperationDto(
        Long assignmentId,
        Long operationId,
        String operationName,
        Long shiftId,
        String coverage,
        Integer durationMin,
        LocalTime startTime,
        LocalTime endTime
) {
    /** The same row under the name the viewer's role calls the operation. */
    public EffectiveAutoOperationDto withOperationName(String name) {
        return new EffectiveAutoOperationDto(assignmentId, operationId, name, shiftId,
                coverage, durationMin, startTime, endTime);
    }

    public static EffectiveAutoOperationDto from(AutoOperationResolver.ResolvedAutoOperation r) {
        return new EffectiveAutoOperationDto(
                r.assignment().getId(),
                r.assignment().getOperation().getId(),
                r.assignment().getOperation().getOpName(),
                r.shift().getId(),
                r.window().coverage().name(),
                r.window().durationMin(),
                r.window().startTime(),
                r.window().endTime()
        );
    }
}
