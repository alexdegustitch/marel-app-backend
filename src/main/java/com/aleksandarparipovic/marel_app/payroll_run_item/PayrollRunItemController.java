package com.aleksandarparipovic.marel_app.payroll_run_item;

import com.aleksandarparipovic.marel_app.payroll_run_item.dto.CustomAdjustmentCreateRequest;
import com.aleksandarparipovic.marel_app.payroll_run_item.dto.PayrollRunItemCreateRequest;
import com.aleksandarparipovic.marel_app.payroll_run_item.dto.PayrollRunItemDetailResponse;
import com.aleksandarparipovic.marel_app.payroll_run_item.dto.PayrollRunItemPatchRequest;
import com.aleksandarparipovic.marel_app.payroll_run_item.dto.PayrollRunItemResponse;
import com.aleksandarparipovic.marel_app.payroll_run_item.dto.RecentPayrollSummaryDto;
import com.aleksandarparipovic.marel_app.payroll_run_item.dto.PayrollRunItemHandoverDto;
import com.aleksandarparipovic.marel_app.payroll_run_item.dto.PayrollRunItemActivityDto;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/payroll-run-items")
@RequiredArgsConstructor
public class PayrollRunItemController {

    private final PayrollRunItemService payrollRunItemService;
    /**
     * Locking asks for the caller's password as well as their permission. Done
     * HERE rather than in the service: it is a question about the session, and a
     * service method that demanded one would demand it from every internal
     * caller that has neither.
     */
    private final com.aleksandarparipovic.marel_app.auth.StepUpVerificationService stepUp;

    // ── The performance mark (ocena) ────────────────────────────────────────
    //
    // Three endpoints rather than three fields on the patch body, because the
    // two halves are held by two different people. Folding them into patch would
    // mean one permission for the whole request and a supervisor who could apply
    // a mark by sending the right JSON.

    /**
     * Gives the mark — chosen from the performance-marks šifarnik by id — or
     * takes it away with a null body value.
     *
     * <p>Changes no figure. The rate only moves when somebody APPLIES the mark,
     * which is the endpoint below and a different permission.
     */
    @PatchMapping("/{id}/performance-mark")
    @PreAuthorize("@perm.has('PAYROLL_MARK_EDIT')")
    public ResponseEntity<PayrollRunItemDetailResponse> setPerformanceMark(
            @PathVariable Long id,
            @RequestBody PerformanceMarkRequest request
    ) {
        return ResponseEntity.ok(payrollRunItemService.setPerformanceMark(id, request.markId()));
    }

    /** Puts the mark in force: the hourly rate becomes the base times the mark. */
    @PostMapping("/{id}/performance-mark/apply")
    @PreAuthorize("@perm.has('PAYROLL_MARK_APPLY')")
    public ResponseEntity<PayrollRunItemDetailResponse> applyPerformanceMark(@PathVariable Long id) {
        return ResponseEntity.ok(payrollRunItemService.applyPerformanceMark(id));
    }

    /** Takes it out of force. The rate returns to its base, exactly. */
    @PostMapping("/{id}/performance-mark/revert")
    @PreAuthorize("@perm.has('PAYROLL_MARK_APPLY')")
    public ResponseEntity<PayrollRunItemDetailResponse> revertPerformanceMark(@PathVariable Long id) {
        return ResponseEntity.ok(payrollRunItemService.revertPerformanceMark(id));
    }

    /**
     * A record rather than a bare id, so that {@code null} can arrive as a real
     * value — {@code {"markId": null}} means "take the mark away", which a
     * plain body could not express. The id is a performance_marks šifarnik row
     * (a dated version), no longer a typed 0–2 multiplier.
     */
    public record PerformanceMarkRequest(Long markId) {
    }

    @GetMapping("/last-activity")
    public ResponseEntity<List<PayrollRunItemActivityDto>> getLastActivity(
            @RequestParam int year,
            @RequestParam int month) {
        return ResponseEntity.ok(payrollRunItemService.getLastActivityByMonth(year, month));
    }

    @GetMapping("/recent")
    public ResponseEntity<List<RecentPayrollSummaryDto>> getRecentByEmployee(
            @RequestParam Long employeeId,
            @RequestParam(defaultValue = "3") int size) {
        return ResponseEntity.ok(payrollRunItemService.getRecentByEmployee(employeeId, size));
    }

    @GetMapping
    public ResponseEntity<List<PayrollRunItemResponse>> findAll() {
        return ResponseEntity.ok(payrollRunItemService.findAll().stream().map(PayrollRunItemResponse::new).toList());
    }

    /**
     * Raw lookup — does NOT trigger version-based recalculation.
     * Use {@code GET /{id}/payroll} for version-aware access.
     */
    @GetMapping("/{id}")
    public ResponseEntity<PayrollRunItemResponse> findById(@PathVariable Long id) {
        return ResponseEntity.ok(new PayrollRunItemResponse(payrollRunItemService.findById(id)));
    }

    /**
     * Payroll-aware access for a single item.
     * <p>
     * Automatically recalculates the item if {@code monthly_reports.version}
     * has advanced past {@code based_on_version}, <b>unless</b> the item is LOCKED.
     *
     * <pre>
     * GET /api/payroll-run-items/{id}/payroll
     * </pre>
     */
    @GetMapping("/{id}/payroll")
    public ResponseEntity<PayrollRunItemResponse> getForPayrollAccess(@PathVariable Long id) {
        return ResponseEntity.ok(new PayrollRunItemResponse(payrollRunItemService.getForPayrollAccess(id)));
    }

    /**
     * @param locale optional override for the document language. Omitted, the
     *               employee's own preferred_locale is used — a payslip is a
     *               document about the employee, not about the clerk opening it.
     *               It selects display names only; every amount is identical in
     *               every locale.
     */
    /*
     * The response is Object because one of the two bodies is a stored document.
     *
     * A reader who has handed this payroll over gets the copy they submitted,
     * replayed from the handover record rather than rebuilt from live rows. It
     * serialises to the same shape as the live response — same fields, same
     * names — so the client cannot tell them apart, which is the intent.
     */
    /**
     * "Pokreni obračun za mesec" — starts the payroll of the month this monthly
     * report belongs to, for every karton the month has. The same step as
     * "Kreiraj kartone" minus creating kartoni, so the same people may take it.
     *
     * <pre>
     * POST /api/payroll-run-items/by-monthly-report/{monthlyReportId}/start-month
     * </pre>
     */
    @PreAuthorize("@perm.has('WORK_RECORD_VIEW')")
    @PostMapping("/by-monthly-report/{monthlyReportId}/start-month")
    public ResponseEntity<Void> startMonth(@PathVariable Long monthlyReportId) {
        payrollRunItemService.startMonthOf(monthlyReportId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/by-monthly-report/{monthlyReportId}/details")
    public ResponseEntity<Object> getDetails(
            @PathVariable Long monthlyReportId,
            @RequestParam(required = false) String locale) {
        return payrollRunItemService.frozenDetails(monthlyReportId)
                .<ResponseEntity<Object>>map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.ok(
                        payrollRunItemService.getDetails(monthlyReportId, locale)));
    }

    /**
     * Returns all items for a payroll run, recalculating any that are stale.
     * LOCKED items are returned as-is.
     *
     * <pre>
     * GET /api/payroll-run-items/by-run/{runId}
     * </pre>
     */
    @GetMapping("/by-run/{runId}")
    public ResponseEntity<List<PayrollRunItemResponse>> getForPayrollRun(@PathVariable Long runId) {
        return ResponseEntity.ok(payrollRunItemService.getForPayrollRun(runId).stream().map(PayrollRunItemResponse::new).toList());
    }

    @PostMapping
    public ResponseEntity<PayrollRunItemResponse> create(@Valid @RequestBody PayrollRunItemCreateRequest request) {
        return ResponseEntity.ok(new PayrollRunItemResponse(payrollRunItemService.create(request)));
    }

    @PatchMapping("/{id}")
    public ResponseEntity<PayrollRunItemDetailResponse> patch(
            @PathVariable Long id,
            @RequestBody PayrollRunItemPatchRequest request) {
        return ResponseEntity.ok(payrollRunItemService.patch(id, request));
    }

    /**
     * Add a hand-made SETTLEMENTS line — a second "Isplaćeno" with its own name.
     * The service refuses anything outside SETTLEMENTS, a locked or handed-over
     * month, and a line the caller's field access does not cover.
     */
    @PostMapping("/{id}/adjustments")
    public ResponseEntity<Void> addCustomSettlementLine(
            @PathVariable Long id,
            @Valid @RequestBody CustomAdjustmentCreateRequest request) {
        payrollRunItemService.addCustomSettlementLine(id, request);
        return ResponseEntity.noContent().build();
    }

    /**
     * Arrange the SETTLEMENTS lines of one payroll, top to bottom. Payroll's
     * own roles only — the service refuses a restricted caller.
     */
    @PatchMapping("/{id}/adjustments/order")
    public ResponseEntity<Void> reorderSettlementLines(
            @PathVariable Long id,
            @RequestBody ReorderRequest request) {
        payrollRunItemService.reorderSettlementLines(id, request.orderedIds());
        return ResponseEntity.noContent().build();
    }

    /** The visible settlement lines, top to bottom, each id at most once. */
    public record ReorderRequest(List<Long> orderedIds) {
    }

    /**
     * Remove any line from this payroll — an archive, not a delete: the row
     * stops reaching the totals, the screen, the PDF and the calculators, but
     * keeps its figures and its audit trail, and never comes back by re-run.
     */
    @DeleteMapping("/{id}/adjustments/{adjustmentId}")
    public ResponseEntity<Void> archiveAdjustmentLine(
            @PathVariable Long id,
            @PathVariable Long adjustmentId) {
        payrollRunItemService.archiveAdjustmentLine(id, adjustmentId);
        return ResponseEntity.noContent().build();
    }

    /**
     * Freeze the item: no recalculation touches it again.
     *
     * <p>POST rather than PATCH because it is an event, not a field. Refused with a
     * list of the lines still waiting for input — a month must not be frozen with a
     * zero nobody decided on.
     */
    /**
     * Freezes the month.
     *
     * <p>Carries the caller's own password on top of PAYROLL_LOCK. Locking
     * publishes the payroll to the employee and closes it to every further edit,
     * and it cannot be taken back by simply doing the opposite — reopening
     * leaves both steps in the history for good. Verified BEFORE anything else,
     * so a wrong password costs no work and changes nothing.
     */
    @PostMapping("/{id}/lock")
    @PreAuthorize("@perm.has('PAYROLL_LOCK')")
    public ResponseEntity<PayrollRunItemResponse> lock(
            @PathVariable Long id,
            @RequestBody(required = false) LockRequest request) {
        stepUp.requireCurrentPassword(request == null ? null : request.password());
        return ResponseEntity.ok(new PayrollRunItemResponse(payrollRunItemService.lock(id)));
    }

    /** The password of the account pressing the button, nobody else's. */
    public record LockRequest(String password) {
    }

    /**
     * The supervisor finishes the month — "odobren".
     *
     * <p>Supervisors as well as admins: this is the shop floor saying its work is
     * done, and the supervisor is the one who knows. Not yet the handover —
     * payroll sees nothing until the month (or one payroll) is SENT below.
     */
    @PostMapping("/{id}/submit")
    @PreAuthorize("@perm.has('PAYROLL_HANDOVER')")
    public ResponseEntity<PayrollRunItemResponse> submit(
            @PathVariable Long id,
            @RequestBody(required = false) HandoverRequest request) {
        String note = request == null ? null : request.note();
        return ResponseEntity.ok(new PayrollRunItemResponse(payrollRunItemService.submit(id, note)));
    }

    /**
     * Hand ONE payroll over to payroll — "predat" — out of turn.
     *
     * <p>The month normally goes over as a whole (send on the payroll-runs
     * endpoint); one payroll alone is the exception, so it asks for the sender's
     * password AND a reason. Password verified first, so a wrong one costs no
     * work and changes nothing.
     */
    @PostMapping("/{id}/send")
    @PreAuthorize("@perm.has('PAYROLL_HANDOVER')")
    public ResponseEntity<PayrollRunItemResponse> send(
            @PathVariable Long id,
            @RequestBody(required = false) SendRequest request) {
        stepUp.requireCurrentPassword(request == null ? null : request.password());
        return ResponseEntity.ok(new PayrollRunItemResponse(
                payrollRunItemService.sendOne(id, request == null ? null : request.note())));
    }

    /** The sender's own password, and why this payroll travels alone. */
    public record SendRequest(String password, String note) {
    }

    /**
     * Send it back for correction.
     *
     * <p>Two acts behind one door, and the service tells them apart by status:
     * an APPROVED month has not left the shop floor, so the supervisor
     * (PAYROLL_HANDOVER) pulls back their own approval; a SENT month is with
     * payroll, and only payroll (PAYROLL_LOCK) hands it back — once sent,
     * payroll may already have worked on it, and taking it back underneath them
     * invalidates that. The supervisor's way back after sending is a change
     * request, which payroll answers.
     */
    @PostMapping("/{id}/return-to-draft")
    @PreAuthorize("@perm.has('PAYROLL_HANDOVER') or @perm.has('PAYROLL_LOCK')")
    public ResponseEntity<PayrollRunItemResponse> returnToDraft(
            @PathVariable Long id,
            @RequestBody(required = false) HandoverRequest request) {
        String note = request == null ? null : request.note();
        return ResponseEntity.ok(new PayrollRunItemResponse(payrollRunItemService.returnToDraft(id, note)));
    }

    /** Every handover step of one item, newest first. */
    @GetMapping("/{id}/handovers")
    public ResponseEntity<List<PayrollRunItemHandoverDto>> handovers(@PathVariable Long id) {
        return ResponseEntity.ok(payrollRunItemService.getHandovers(id));
    }

    /** The payroll exactly as it stood at one handover. */
    @GetMapping("/{id}/handovers/{handoverId}/snapshot")
    public ResponseEntity<Map<String, Object>> handoverSnapshot(
            @PathVariable Long id, @PathVariable Long handoverId) {
        return payrollRunItemService.getHandoverSnapshot(handoverId)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    /** Optional note; on a return it is the reason. */
    public record HandoverRequest(String note) {
    }

    /** Reopen a frozen item. Separate permission, separate audit entry. */
    @PostMapping("/{id}/unlock")
    @PreAuthorize("@perm.has('PAYROLL_LOCK')")
    public ResponseEntity<PayrollRunItemResponse> unlock(@PathVariable Long id) {
        return ResponseEntity.ok(new PayrollRunItemResponse(payrollRunItemService.unlock(id)));
    }

    @PutMapping("/{id}")
    public ResponseEntity<PayrollRunItemResponse> update(@PathVariable Long id, @RequestBody PayrollRunItem entity) {
        return ResponseEntity.ok(new PayrollRunItemResponse(payrollRunItemService.update(id, entity)));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        payrollRunItemService.delete(id);
        return ResponseEntity.noContent().build();
    }
}
