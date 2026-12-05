package com.aleksandarparipovic.marel_app.auto_operation.dto;

import com.aleksandarparipovic.marel_app.auto_operation.AutoOperationWindowSpec;
import com.aleksandarparipovic.marel_app.auto_operation.EmployeeAutoOperation;

import java.time.LocalTime;

/**
 * One assignment on the employee's page. The own window fields are NULL when
 * the assignment inherits; {@code effective} is what actually governs — the
 * own window, or the inherited default — and NULL only when the default this
 * row leans on has since been archived (a gap the screen should show).
 */
public record EmployeeAutoOperationDto(
        Long id,
        Long operationId,
        String operationName,
        Long shiftId,
        String shiftCode,
        String coverage,
        Integer durationMin,
        LocalTime startTime,
        LocalTime endTime,
        String note,
        EffectiveWindow effective
) {
    public record EffectiveWindow(String coverage, Integer durationMin,
                                  LocalTime startTime, LocalTime endTime) {
        public static EffectiveWindow from(AutoOperationWindowSpec spec) {
            return new EffectiveWindow(spec.coverage().name(), spec.durationMin(),
                    spec.startTime(), spec.endTime());
        }
    }

    /** The same row under the name the viewer's role calls the operation. */
    public EmployeeAutoOperationDto withOperationName(String name) {
        return new EmployeeAutoOperationDto(id, operationId, name, shiftId, shiftCode,
                coverage, durationMin, startTime, endTime, note, effective);
    }

    public static EmployeeAutoOperationDto from(EmployeeAutoOperation row, AutoOperationWindowSpec effective) {
        return new EmployeeAutoOperationDto(
                row.getId(),
                row.getOperation().getId(),
                row.getOperation().getOpName(),
                row.getShift() != null ? row.getShift().getId() : null,
                row.getShift() != null ? row.getShift().getShiftCode() : null,
                row.getCoverage() != null ? row.getCoverage().name() : null,
                row.getDurationMin(),
                row.getStartTime(),
                row.getEndTime(),
                row.getNote(),
                effective != null ? EffectiveWindow.from(effective) : null
        );
    }
}
