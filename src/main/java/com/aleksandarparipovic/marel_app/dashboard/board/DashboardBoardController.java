package com.aleksandarparipovic.marel_app.dashboard.board;

import com.aleksandarparipovic.marel_app.auth.CurrentUserService;
import com.aleksandarparipovic.marel_app.dashboard.board.dto.CatalogHealth;
import com.aleksandarparipovic.marel_app.dashboard.board.dto.DayAgenda;
import com.aleksandarparipovic.marel_app.dashboard.board.dto.OrdersBoard;
import com.aleksandarparipovic.marel_app.dashboard.board.dto.PayrollMonth;
import com.aleksandarparipovic.marel_app.dashboard.board.dto.ShiftGaps;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

/**
 * The parts of the control board, one read each, so a part that fails or is slow
 * takes nothing else down with it.
 *
 * <p>The orders half asks for the right to read orders rather than for a board's
 * own permission: every role that may read them sees the same thing.
 */
@RestController
@RequestMapping("/api/dashboard")
@RequiredArgsConstructor
public class DashboardBoardController {

    private final ShiftGapService shiftGapService;
    private final DayBoardService dayBoardService;
    private final OrdersBoardService ordersBoardService;
    private final CatalogHealthQueryRepository catalogHealth;
    private final CurrentUserService currentUserService;

    @GetMapping("/shift-gaps")
    @PreAuthorize("@perm.has('DASHBOARD_SUPERVISOR_VIEW')")
    public ResponseEntity<ShiftGaps.Day> shiftGaps(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return ResponseEntity.ok(shiftGapService.day(date == null ? LocalDate.now() : date));
    }

    @GetMapping("/shift-gaps/earlier")
    @PreAuthorize("@perm.has('DASHBOARD_SUPERVISOR_VIEW')")
    public ResponseEntity<ShiftGaps.Earlier> earlierShiftGaps(@RequestParam(defaultValue = "50") int limit) {
        return ResponseEntity.ok(shiftGapService.earlier(LocalDate.now(), limit));
    }

    @PostMapping("/shift-gaps/reviews")
    @PreAuthorize("@perm.has('DASHBOARD_SUPERVISOR_VIEW')")
    public ResponseEntity<ShiftGaps.ReviewResponse> reviewShiftGaps(
            @Valid @RequestBody ShiftGaps.ReviewRequest request) {
        return ResponseEntity.ok(new ShiftGaps.ReviewResponse(
                shiftGapService.review(request.gaps(), currentUserService.getCurrentUserId())));
    }

    @DeleteMapping("/shift-gaps/reviews")
    @PreAuthorize("@perm.has('DASHBOARD_SUPERVISOR_VIEW')")
    public ResponseEntity<Void> withdrawShiftGapReviews(@RequestParam List<Long> ids) {
        shiftGapService.withdraw(ids, currentUserService.getCurrentUserId());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/agenda")
    @PreAuthorize("@perm.has('DASHBOARD_SUPERVISOR_VIEW')")
    public ResponseEntity<DayAgenda> agenda() {
        return ResponseEntity.ok(dayBoardService.agenda(LocalDate.now()));
    }

    @GetMapping("/payroll-month")
    @PreAuthorize("@perm.has('DASHBOARD_SUPERVISOR_VIEW')")
    public ResponseEntity<PayrollMonth> payrollMonth() {
        return ResponseEntity.ok(dayBoardService.payrollMonth(LocalDate.now()));
    }

    @GetMapping("/catalog")
    @PreAuthorize("@perm.has('DASHBOARD_SUPERVISOR_VIEW')")
    public ResponseEntity<CatalogHealth> catalog() {
        return ResponseEntity.ok(catalogHealth.load(LocalDate.now()));
    }

    @GetMapping("/orders")
    @PreAuthorize("@perm.has('PRODUCTION_ORDER_VIEW')")
    public ResponseEntity<OrdersBoard> orders() {
        return ResponseEntity.ok(ordersBoardService.load(currentUserService.getCurrentUserId()));
    }

    /** The caller's own requests, so signing in is all it asks for. */
    @GetMapping("/my-answers")
    public ResponseEntity<OrdersBoard.Answers> myAnswers() {
        return ResponseEntity.ok(ordersBoardService.answers(currentUserService.getCurrentUserId()));
    }
}
