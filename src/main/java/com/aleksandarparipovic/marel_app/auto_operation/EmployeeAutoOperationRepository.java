package com.aleksandarparipovic.marel_app.auto_operation;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface EmployeeAutoOperationRepository extends JpaRepository<EmployeeAutoOperation, Long> {

    /**
     * Every šifarnik default, live and archived alike — the admin screen shows
     * both. Operation and shift are fetched along: the list is the screen.
     */
    @Query("""
            SELECT e FROM EmployeeAutoOperation e
            JOIN FETCH e.operation o
            LEFT JOIN FETCH e.shift s
            WHERE e.employee IS NULL
            ORDER BY lower(o.opName), s.startTime NULLS FIRST
            """)
    List<EmployeeAutoOperation> findDefaults();

    /** The live defaults only — what resolution and the pickers read. */
    @Query("""
            SELECT e FROM EmployeeAutoOperation e
            JOIN FETCH e.operation o
            LEFT JOIN FETCH e.shift s
            WHERE e.employee IS NULL AND e.archivedAt IS NULL
            ORDER BY lower(o.opName), s.startTime NULLS FIRST
            """)
    List<EmployeeAutoOperation> findLiveDefaults();

    /** This employee's live assignments, operation and shift fetched along. */
    @Query("""
            SELECT e FROM EmployeeAutoOperation e
            JOIN FETCH e.operation o
            LEFT JOIN FETCH e.shift s
            WHERE e.employee.id = :employeeId AND e.archivedAt IS NULL
            ORDER BY lower(o.opName), s.startTime NULLS FIRST
            """)
    List<EmployeeAutoOperation> findLiveAssignments(@Param("employeeId") Long employeeId);

    /**
     * The live rule occupying exactly this (operation, shift-or-all,
     * employee-or-default) slot — the friendly pre-check for
     * uq_eao_one_live_rule, asked before the index refuses with a raw error.
     */
    @Query("""
            SELECT e FROM EmployeeAutoOperation e
            WHERE e.operation.id = :operationId
              AND e.archivedAt IS NULL
              AND ((:shiftId IS NULL AND e.shift IS NULL) OR e.shift.id = :shiftId)
              AND ((:employeeId IS NULL AND e.employee IS NULL) OR e.employee.id = :employeeId)
            """)
    Optional<EmployeeAutoOperation> findLiveRule(@Param("operationId") Long operationId,
                                                 @Param("shiftId") Long shiftId,
                                                 @Param("employeeId") Long employeeId);
}
