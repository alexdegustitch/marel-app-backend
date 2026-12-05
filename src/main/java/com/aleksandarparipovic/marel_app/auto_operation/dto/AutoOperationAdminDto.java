package com.aleksandarparipovic.marel_app.auto_operation.dto;

import com.aleksandarparipovic.marel_app.auto_operation.EmployeeAutoOperation;

import java.time.LocalTime;
import java.time.OffsetDateTime;

/** One šifarnik default for the "Automatske operacije" screen. */
public record AutoOperationAdminDto(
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
        boolean isActive,
        OffsetDateTime archivedAt
) {
    /** The same row under the name the viewer's role calls the operation. */
    public AutoOperationAdminDto withOperationName(String name) {
        return new AutoOperationAdminDto(id, operationId, name, shiftId, shiftCode,
                coverage, durationMin, startTime, endTime, note, isActive, archivedAt);
    }

    public static AutoOperationAdminDto from(EmployeeAutoOperation row) {
        return new AutoOperationAdminDto(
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
                row.getArchivedAt() == null,
                row.getArchivedAt()
        );
    }
}
