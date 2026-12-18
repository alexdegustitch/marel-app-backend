package com.aleksandarparipovic.marel_app.employee_payroll_tracking;

import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Whether a worker's obračun is kept here. Guarded like the rest of
 * {@code /api/employees/**}: whoever may change a worker may change this.
 */
@RestController
@RequestMapping("/api/employees/{employeeId}/payroll-tracking")
@RequiredArgsConstructor
public class EmployeePayrollTrackingController {

    private final EmployeePayrollTrackingService service;

    /** The months switching to {@code tracked} would touch, for the dialog. */
    @GetMapping("/preview")
    public EmployeePayrollTrackingService.TrackingPreview preview(
            @PathVariable Long employeeId,
            @RequestParam boolean tracked) {
        return service.preview(employeeId, tracked);
    }

    @PutMapping
    public EmployeePayrollTrackingService.TrackingPreview change(
            @PathVariable Long employeeId,
            @RequestBody EmployeePayrollTrackingService.ChangeRequest request) {
        return service.change(employeeId, request);
    }
}
