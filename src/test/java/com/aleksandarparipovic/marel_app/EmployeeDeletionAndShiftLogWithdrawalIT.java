package com.aleksandarparipovic.marel_app;

import com.aleksandarparipovic.marel_app.common.ConflictException;
import com.aleksandarparipovic.marel_app.common.WrongPasswordException;
import com.aleksandarparipovic.marel_app.employee.EmployeeDeletionService;
import com.aleksandarparipovic.marel_app.employee_record.EmployeeRecordArchiveService;
import com.aleksandarparipovic.marel_app.employee_record.EmployeeRecordService;
import com.aleksandarparipovic.marel_app.production_order_progress.OrderProgressQueryRepository;
import com.aleksandarparipovic.marel_app.production_order_progress.dto.OperationOutputRow;
import com.aleksandarparipovic.marel_app.support.AbstractIntegrationTest;
import com.aleksandarparipovic.marel_app.support.PayrollScenarioFixture;
import com.aleksandarparipovic.marel_app.work_shift.WorkShiftService;
import com.aleksandarparipovic.marel_app.work_shift.dto.WorkShiftCreateRequest;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Two decisions of 2026-12-03, pinned together because the second rests on the
 * first:
 *
 * <ol>
 *   <li>A withdrawn shift takes its work logs with it, so its pieces stop
 *       counting toward the order; restore brings back exactly those. A shift
 *       whose work counts toward a DELIVERED order can be neither withdrawn nor
 *       restored.</li>
 *   <li>A worker with no live work can be deleted outright, together with
 *       archived kartoni and shifts; a linked login only loses the link.</li>
 * </ol>
 */
@Transactional
class EmployeeDeletionAndShiftLogWithdrawalIT extends AbstractIntegrationTest {

    @Autowired private WorkShiftService workShiftService;
    @Autowired private EmployeeRecordService recordService;
    @Autowired private EmployeeRecordArchiveService recordArchiveService;
    @Autowired private EmployeeDeletionService deletionService;
    @Autowired private OrderProgressQueryRepository progressRepository;
    @Autowired private PayrollScenarioFixture fixture;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private EntityManager entityManager;

    private static final String PASSWORD = "tajna-123";

    private record Setup(Long employeeId, Long supervisorId, Long categoryId, Long shiftTypeId,
                         Long operationId, Long orderId) {}

    @AfterEach
    void clearAuth() {
        SecurityContextHolder.clearContext();
    }

    @SuppressWarnings("unchecked")
    private Setup setUp() {
        var scenario = fixture.scenario().build();
        var operation = fixture.operation(scenario.workCategory(), 10);
        Long supervisorId = ((Number) entityManager
                .createNativeQuery("SELECT id FROM users ORDER BY id LIMIT 1")
                .getSingleResult()).longValue();
        entityManager.createNativeQuery("""
                INSERT INTO shifts (shift_code, name, start_time, end_time, is_active)
                SELECT 'S1','Prva smena','06:00'::time,'14:00'::time, TRUE
                WHERE NOT EXISTS (SELECT 1 FROM shifts x WHERE x.shift_code = 'S1')""")
                .executeUpdate();
        Long orderId = ((Number) entityManager.createNativeQuery("""
                INSERT INTO production_orders (code, name) VALUES ('NAL-DEL-1', 'Test nalog')
                RETURNING id""").getSingleResult()).longValue();
        entityManager.flush();

        List<Object[]> shifts = entityManager
                .createNativeQuery("SELECT id, start_time FROM shifts ORDER BY start_time")
                .getResultList();
        return new Setup(scenario.employee().getId(), supervisorId, scenario.workCategory().getId(),
                ((Number) shifts.getFirst()[0]).longValue(), operation.getId(), orderId);
    }

    private Long createShift(Setup s, String workDate) {
        WorkShiftCreateRequest req = new WorkShiftCreateRequest();
        req.setEmployeeId(s.employeeId());
        req.setWorkDate(workDate);
        req.setShiftType(s.shiftTypeId());
        req.setWorkCategoryCodeId(s.categoryId());
        req.setSupervisorId(s.supervisorId());
        return workShiftService.createShift(req).id();
    }

    private Long addLog(Setup s, Long shiftId, String day, int startHour, int quantity) {
        Long id = ((Number) entityManager.createNativeQuery("""
                INSERT INTO work_logs (work_shift_id, operation_id, work_code_category_id, production_order_id,
                                       start_at, end_at, quantity, scrap, is_active, created_at)
                VALUES (:shiftId, :operationId, :categoryId, :orderId,
                        CAST(:startAt AS timestamptz), CAST(:endAt AS timestamptz), :quantity, 0, TRUE, now())
                RETURNING id""")
                .setParameter("shiftId", shiftId)
                .setParameter("operationId", s.operationId())
                .setParameter("categoryId", s.categoryId())
                .setParameter("orderId", s.orderId())
                .setParameter("startAt", day + " " + String.format("%02d", startHour) + ":00+02")
                .setParameter("endAt", day + " " + String.format("%02d", startHour + 1) + ":00+02")
                .setParameter("quantity", quantity)
                .getSingleResult()).longValue();
        entityManager.flush();
        return id;
    }

    private long donePieces(Setup s) {
        return progressRepository.findOutput(List.of(s.orderId())).stream()
                .mapToLong(OperationOutputRow::getDonePieces).sum();
    }

    private boolean logIsLive(Long logId) {
        return (Boolean) entityManager.createNativeQuery(
                        "SELECT is_active AND archived_at IS NULL FROM work_logs WHERE id = :id")
                .setParameter("id", logId).getSingleResult();
    }

    private void deliver(Setup s) {
        entityManager.createNativeQuery("UPDATE production_orders SET status = 'DELIVERED' WHERE id = :id")
                .setParameter("id", s.orderId()).executeUpdate();
        entityManager.flush();
    }

    private long count(String sql, Long id) {
        return ((Number) entityManager.createNativeQuery(sql).setParameter("id", id)
                .getSingleResult()).longValue();
    }

    /** Signs in as the first user, with a known password. */
    private void signIn(Long userId) {
        entityManager.createNativeQuery("UPDATE users SET password_hash = :h WHERE id = :id")
                .setParameter("h", passwordEncoder.encode(PASSWORD))
                .setParameter("id", userId).executeUpdate();
        String username = (String) entityManager.createNativeQuery("SELECT username FROM users WHERE id = :id")
                .setParameter("id", userId).getSingleResult();
        entityManager.flush();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(username, null, List.of()));
    }

    // ── 1. The logs go down with the shift ──────────────────────────────────

    @Test
    @DisplayName("archiving a shift withdraws its logs from order progress; restore brings back only those")
    void shiftArchiveTakesTheLogsAndRestoreReturnsThem() {
        Setup s = setUp();
        Long shiftId = createShift(s, "2026-09-02");
        Long kept = addLog(s, shiftId, "2026-09-02", 6, 5);
        Long removedEarlier = addLog(s, shiftId, "2026-09-02", 7, 3);
        entityManager.createNativeQuery("UPDATE work_logs SET is_active = FALSE WHERE id = :id")
                .setParameter("id", removedEarlier).executeUpdate();
        entityManager.flush();
        assertThat(donePieces(s)).isEqualTo(5);

        workShiftService.archive(shiftId, "greška");
        entityManager.flush();
        entityManager.clear();

        assertThat(donePieces(s)).isZero();
        assertThat(logIsLive(kept)).isFalse();

        workShiftService.restore(shiftId);
        entityManager.flush();
        entityManager.clear();

        assertThat(donePieces(s)).isEqualTo(5);
        assertThat(logIsLive(kept)).isTrue();
        // Removed on its own before the shift went down — stays removed.
        assertThat(logIsLive(removedEarlier)).isFalse();
    }

    @Test
    @DisplayName("a shift whose work counts toward a DELIVERED order cannot be archived")
    void deliveredOrderBlocksArchive() {
        Setup s = setUp();
        Long shiftId = createShift(s, "2026-09-02");
        addLog(s, shiftId, "2026-09-02", 6, 5);
        deliver(s);

        assertThatThrownBy(() -> workShiftService.archive(shiftId, null))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("isporučenom nalogu (NAL-DEL-1)");
        assertThat(donePieces(s)).isEqualTo(5);
    }

    @Test
    @DisplayName("…nor restored once the order was delivered in the meantime")
    void deliveredOrderBlocksRestore() {
        Setup s = setUp();
        Long shiftId = createShift(s, "2026-09-02");
        addLog(s, shiftId, "2026-09-02", 6, 5);
        workShiftService.archive(shiftId, null);
        entityManager.flush();
        deliver(s);

        assertThatThrownBy(() -> workShiftService.restore(shiftId))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("ne može se vratiti");
    }

    @Test
    @DisplayName("a karton archive and restore carry the logs through its shifts")
    void kartonCascadeCarriesTheLogs() {
        Setup s = setUp();
        Long shiftId = createShift(s, "2026-09-02");
        Long logId = addLog(s, shiftId, "2026-09-02", 6, 4);
        Long kartonId = recordService.findRecordIdForEmployeeAndMonth(s.employeeId(), 2026, 9).orElseThrow();

        recordArchiveService.archive(kartonId, null);
        entityManager.flush();
        entityManager.clear();
        assertThat(logIsLive(logId)).isFalse();
        assertThat(donePieces(s)).isZero();

        recordArchiveService.restore(kartonId);
        entityManager.flush();
        entityManager.clear();
        assertThat(logIsLive(logId)).isTrue();
        assertThat(donePieces(s)).isEqualTo(4);
    }

    // ── 2. Deleting the worker ──────────────────────────────────────────────

    @Test
    @DisplayName("a worker with a live shift cannot be deleted")
    void liveShiftBlocksDelete() {
        Setup s = setUp();
        createShift(s, "2026-09-02");
        signIn(s.supervisorId());

        var preview = deletionService.preview(s.employeeId());
        assertThat(preview.deletable()).isFalse();
        assertThat(preview.blockers()).anyMatch(b -> b.contains("aktivnu smenu"));

        assertThatThrownBy(() -> deletionService.delete(s.employeeId(), PASSWORD))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    @DisplayName("once the karton is archived the worker is deleted with everything, and the login keeps only itself")
    void archivedWorkIsDeletedWithTheWorker() {
        Setup s = setUp();
        Long shiftId = createShift(s, "2026-09-02");
        addLog(s, shiftId, "2026-09-02", 6, 4);
        Long kartonId = recordService.findRecordIdForEmployeeAndMonth(s.employeeId(), 2026, 9).orElseThrow();
        recordArchiveService.archive(kartonId, null);

        // A login account linked to the worker.
        Long linkedUserId = ((Number) entityManager.createNativeQuery(
                "SELECT id FROM users WHERE employee_id IS NULL ORDER BY id DESC LIMIT 1").getSingleResult()).longValue();
        entityManager.createNativeQuery("UPDATE users SET employee_id = :e WHERE id = :u")
                .setParameter("e", s.employeeId()).setParameter("u", linkedUserId).executeUpdate();
        entityManager.flush();
        signIn(s.supervisorId());

        var preview = deletionService.preview(s.employeeId());
        assertThat(preview.blockers()).isEmpty();
        assertThat(preview.kartoni()).isEqualTo(1);
        assertThat(preview.archivedShifts()).isEqualTo(1);
        assertThat(preview.linkedUsername()).isNotNull();

        deletionService.delete(s.employeeId(), PASSWORD);
        entityManager.flush();
        entityManager.clear();

        assertThat(count("SELECT COUNT(*) FROM employees WHERE id = :id", s.employeeId())).isZero();
        assertThat(count("SELECT COUNT(*) FROM work_shifts WHERE employee_id = :id", s.employeeId())).isZero();
        assertThat(count("SELECT COUNT(*) FROM employee_records WHERE employee_id = :id", s.employeeId())).isZero();
        assertThat(count("SELECT COUNT(*) FROM payroll_run_items WHERE employee_id = :id", s.employeeId())).isZero();
        assertThat(count("SELECT COUNT(*) FROM work_logs WHERE work_shift_id = :id", shiftId)).isZero();
        assertThat(count("SELECT COUNT(*) FROM users WHERE id = :id", linkedUserId)).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM users WHERE employee_id IS NOT NULL AND id = :id", linkedUserId)).isZero();
        assertThat(donePieces(s)).isZero();
    }

    @Test
    @DisplayName("a worker with no shifts at all is deletable straight away")
    void emptyWorkerIsDeletable() {
        Setup s = setUp();
        signIn(s.supervisorId());

        deletionService.delete(s.employeeId(), PASSWORD);
        entityManager.flush();
        assertThat(count("SELECT COUNT(*) FROM employees WHERE id = :id", s.employeeId())).isZero();
    }

    @Test
    @DisplayName("the worker's automatic-operation assignments go with them; the šifarnik default stays")
    void autoOperationAssignmentsGoWithTheWorker() {
        Setup s = setUp();
        Long defaultId = ((Number) entityManager.createNativeQuery("""
                INSERT INTO employee_auto_operations (employee_id, operation_id, coverage, duration_min)
                VALUES (NULL, :op, 'SHIFT_END', 15) RETURNING id""")
                .setParameter("op", s.operationId()).getSingleResult()).longValue();
        entityManager.createNativeQuery("""
                INSERT INTO employee_auto_operations (employee_id, operation_id)
                VALUES (:e, :op)""")
                .setParameter("e", s.employeeId()).setParameter("op", s.operationId()).executeUpdate();
        entityManager.flush();
        signIn(s.supervisorId());

        deletionService.delete(s.employeeId(), PASSWORD);
        entityManager.flush();

        assertThat(count("SELECT COUNT(*) FROM employees WHERE id = :id", s.employeeId())).isZero();
        assertThat(count("SELECT COUNT(*) FROM employee_auto_operations WHERE employee_id = :id", s.employeeId())).isZero();
        assertThat(count("SELECT COUNT(*) FROM employee_auto_operations WHERE id = :id", defaultId)).isEqualTo(1);
    }

    @Test
    @DisplayName("a payroll handed over refuses the delete, and a wrong password refuses it first")
    void closedPayrollAndWrongPassword() {
        Setup s = setUp();
        Long shiftId = createShift(s, "2026-09-02");
        workShiftService.archive(shiftId, null);
        signIn(s.supervisorId());

        assertThatThrownBy(() -> deletionService.delete(s.employeeId(), "pogresna"))
                .isInstanceOf(WrongPasswordException.class);

        int closed = entityManager.createNativeQuery(
                        "UPDATE payroll_run_items SET status = 'APPROVED' WHERE employee_id = :id")
                .setParameter("id", s.employeeId()).executeUpdate();
        entityManager.flush();
        assertThat(closed).as("the fixture month carries a payroll item").isPositive();

        assertThatThrownBy(() -> deletionService.delete(s.employeeId(), PASSWORD))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("obračun");
    }
}
