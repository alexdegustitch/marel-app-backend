package com.aleksandarparipovic.marel_app.auto_operation;

import com.aleksandarparipovic.marel_app.auto_operation.dto.EffectiveAutoOperationDto;
import com.aleksandarparipovic.marel_app.auto_operation.dto.EmployeeAutoOperationDto;
import com.aleksandarparipovic.marel_app.auto_operation.dto.UpsertEmployeeAutoOperationRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

/**
 * A person's automatic operations. Lives under /api/employees/** so the same
 * door (EMPLOYEE_VIEW) that opens the worker's page opens this, exactly like
 * the shift-times and shift-breaks beside it.
 */
@RestController
@RequestMapping("/api/employees/{employeeId}/auto-operations")
@RequiredArgsConstructor
public class EmployeeAutoOperationController {

    private final EmployeeAutoOperationService service;

    /** The live assignments, each with the window that governs it. */
    @GetMapping
    public ResponseEntity<List<EmployeeAutoOperationDto>> list(@PathVariable Long employeeId) {
        return ResponseEntity.ok(service.list(employeeId));
    }

    /**
     * What the "Nova smena" form offers to tick — expanded per active shift,
     * windows resolved. {@code date} is accepted for symmetry with the sibling
     * endpoints; the rules are not dated, so it does not change the answer.
     */
    @GetMapping("/effective")
    public ResponseEntity<List<EffectiveAutoOperationDto>> effective(
            @PathVariable Long employeeId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date
    ) {
        return ResponseEntity.ok(service.effective(employeeId));
    }

    /** Give the employee one recurrence — inheriting the default's window, or their own. */
    @PostMapping
    public ResponseEntity<EmployeeAutoOperationDto> create(
            @PathVariable Long employeeId,
            @Valid @RequestBody UpsertEmployeeAutoOperationRequest request
    ) {
        return ResponseEntity.ok(service.create(employeeId, request));
    }

    @PatchMapping("/{assignmentId}")
    public ResponseEntity<EmployeeAutoOperationDto> update(
            @PathVariable Long employeeId,
            @PathVariable Long assignmentId,
            @Valid @RequestBody UpsertEmployeeAutoOperationRequest request
    ) {
        return ResponseEntity.ok(service.update(employeeId, assignmentId, request));
    }

    /** Withdraw an assignment — the operation stops being drawn for this person. */
    @DeleteMapping("/{assignmentId}")
    public ResponseEntity<Void> archive(
            @PathVariable Long employeeId,
            @PathVariable Long assignmentId
    ) {
        service.archive(employeeId, assignmentId);
        return ResponseEntity.noContent().build();
    }
}
