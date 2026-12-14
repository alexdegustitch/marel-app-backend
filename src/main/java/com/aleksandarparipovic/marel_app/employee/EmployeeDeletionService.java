package com.aleksandarparipovic.marel_app.employee;

import com.aleksandarparipovic.marel_app.auth.CurrentUserService;
import com.aleksandarparipovic.marel_app.common.ConflictException;
import com.aleksandarparipovic.marel_app.common.WrongPasswordException;
import com.aleksandarparipovic.marel_app.employee.repository.EmployeeRepository;
import com.aleksandarparipovic.marel_app.user.User;
import com.aleksandarparipovic.marel_app.user.UserRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

/**
 * Deleting a worker outright — for a person entered by mistake, or one who
 * never really started.
 *
 * <p><b>Why not just archive.</b> Archiving is "stopped working" (the Bivši
 * radnici tab) and keeps everything. A worker who never worked has nothing
 * worth keeping, and archiving would leave permanent litter in every picker.
 *
 * <p><b>When it is allowed</b> (owner's decision, 2026-12-03): the worker has
 * no LIVE work. Kartoni may exist — live or archived — but every shift in them
 * must be archived; archived kartoni and shifts are deleted together with the
 * worker. Refused while:
 * <ul>
 *   <li>any shift is live — archive it (or its karton) first;</li>
 *   <li>any work log still counts toward an order — since V83 a withdrawn shift
 *       takes its logs with it, so this only catches shifts archived earlier
 *       whose work sits on a DELIVERED order;</li>
 *   <li>any payroll item is APPROVED, SENT or LOCKED — a handed-over payroll is
 *       a record of pay and is never deleted.</li>
 * </ul>
 *
 * <p><b>What happens to a linked login account:</b> it stays, only the link is
 * cleared. The account may have written orders, notes and requests of its own.
 *
 * <p>Password required. The audit trail is not lost — the audit triggers fire
 * on DELETE and keep every removed row with the actor who removed it.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class EmployeeDeletionService {

    private final EmployeeRepository employeeRepository;
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final CurrentUserService currentUserService;
    private final EntityManager entityManager;
    private final com.aleksandarparipovic.marel_app.image.ImageRepository imageRepository;
    private final com.aleksandarparipovic.marel_app.image.ImageService imageService;

    /**
     * What a delete would refuse on and what it would take with it, so the
     * screen can say so before asking for a password.
     */
    public record DeletePreview(
            boolean deletable,
            List<String> blockers,
            long kartoni,
            long archivedShifts,
            String linkedUsername
    ) {}

    @Transactional(readOnly = true)
    public DeletePreview preview(Long employeeId) {
        requireEmployee(employeeId);

        long liveShifts = count("""
                SELECT COUNT(*) FROM work_shifts
                WHERE employee_id = :id AND archived_at IS NULL""", employeeId);
        long liveOrderWork = count("""
                SELECT COUNT(*) FROM work_logs wl
                JOIN work_shifts ws ON ws.id = wl.work_shift_id
                WHERE ws.employee_id = :id
                  AND wl.production_order_id IS NOT NULL
                  AND wl.is_active
                  AND wl.archived_at IS NULL""", employeeId);
        long closedPayroll = count("""
                SELECT COUNT(*) FROM payroll_run_items
                WHERE employee_id = :id
                  AND status IN ('APPROVED', 'SENT', 'LOCKED')""", employeeId);

        List<String> blockers = new ArrayList<>();
        if (liveShifts > 0) {
            blockers.add("Radnik ima " + liveShifts + " " + plural(liveShifts, "aktivnu smenu", "aktivne smene", "aktivnih smena")
                    + ". Arhivirajte smene ili karton pre brisanja.");
        }
        if (liveOrderWork > 0) {
            blockers.add("Rad radnika se još broji u napretku naloga (" + liveOrderWork + " "
                    + plural(liveOrderWork, "stavka", "stavke", "stavki") + ").");
        }
        if (closedPayroll > 0) {
            blockers.add("Radnik ima obračun koji je odobren, predat ili zaključan.");
        }

        long kartoni = count("SELECT COUNT(*) FROM employee_records WHERE employee_id = :id", employeeId);
        long archivedShifts = count("""
                SELECT COUNT(*) FROM work_shifts
                WHERE employee_id = :id AND archived_at IS NOT NULL""", employeeId);
        String linkedUsername = userRepository.findByEmployee_Id(employeeId)
                .map(User::getUsername)
                .orElse(null);

        return new DeletePreview(blockers.isEmpty(), blockers, kartoni, archivedShifts, linkedUsername);
    }

    @Transactional
    public void delete(Long employeeId, String password) {
        verifyPassword(password);
        Employee employee = requireEmployee(employeeId);

        DeletePreview preview = preview(employeeId);
        if (!preview.deletable()) {
            throw new ConflictException(String.join(" ", preview.blockers()));
        }

        // Children first, in foreign-key order. Rows hanging off a deleted
        // parent by ON DELETE CASCADE are named in the comments, not deleted
        // by hand.

        // Payroll (DRAFT only — anything further was refused above).
        exec("""
                DELETE FROM employee_payroll_run_item_updates
                WHERE payroll_run_item_id IN (SELECT id FROM payroll_run_items WHERE employee_id = :id)""", employeeId);
        // + categories, adjustments, time adjustments, handovers, change requests
        exec("DELETE FROM payroll_run_items WHERE employee_id = :id", employeeId);

        // Reports and their queues.
        exec("""
                DELETE FROM monthly_reports
                WHERE employee_record_id IN (SELECT id FROM employee_records WHERE employee_id = :id)""", employeeId);
        exec("DELETE FROM monthly_report_recalc_queue WHERE employee_id = :id", employeeId);
        exec("""
                DELETE FROM daily_report_recalc_queue
                WHERE employee_id = :id
                   OR work_shift_id IN (SELECT id FROM work_shifts WHERE employee_id = :id)""", employeeId);
        exec("""
                DELETE FROM daily_reports
                WHERE employee_id = :id
                   OR work_shift_id IN (SELECT id FROM work_shifts WHERE employee_id = :id)""", employeeId);

        // Absences and overtime (+ absence_compensations).
        exec("DELETE FROM absence_records WHERE employee_id = :id", employeeId);
        exec("DELETE FROM overtime_records WHERE employee_id = :id", employeeId);

        // Work (all of it on archived shifts — live ones were refused above).
        exec("DELETE FROM work_log_facts WHERE employee_id = :id", employeeId);
        exec("""
                DELETE FROM work_logs
                WHERE work_shift_id IN (SELECT id FROM work_shifts WHERE employee_id = :id)""", employeeId);
        exec("DELETE FROM work_shifts WHERE employee_id = :id", employeeId);

        // Kartoni.
        exec("""
                DELETE FROM employee_record_updates
                WHERE employee_record_id IN (SELECT id FROM employee_records WHERE employee_id = :id)""", employeeId);
        exec("DELETE FROM employee_records WHERE employee_id = :id", employeeId);

        // The worker's dated facts (+ compensation scheme and payroll value
        // history, which cascade).
        exec("DELETE FROM employees_bonus_history WHERE employee_id = :id", employeeId);
        exec("DELETE FROM employee_employment_periods WHERE employee_id = :id", employeeId);
        exec("DELETE FROM department_head_periods WHERE employee_id = :id", employeeId);
        exec("DELETE FROM employee_work_category_periods WHERE employee_id = :id", employeeId);
        exec("DELETE FROM employee_leave_periods WHERE employee_id = :id", employeeId);
        exec("DELETE FROM employee_shift_time_periods WHERE employee_id = :id", employeeId);
        exec("DELETE FROM employee_shift_break_periods WHERE employee_id = :id", employeeId);
        // The person's automatic-operation assignments (V84). Šifarnik defaults
        // have employee_id NULL and are untouched.
        exec("DELETE FROM employee_auto_operations WHERE employee_id = :id", employeeId);

        // The profile photo (V101) — detached through the service so the stored
        // file goes with it; the FK cascade alone would leave the file orphaned.
        imageRepository.findByEmployee_IdOrderBySortOrderAscIdAsc(employeeId)
                .forEach(image -> imageService.detach(image.getId()));

        // A linked login stays; only the link goes.
        exec("UPDATE users SET employee_id = NULL WHERE employee_id = :id", employeeId);

        entityManager.flush();
        entityManager.clear();
        exec("DELETE FROM employees WHERE id = :id", employeeId);

        log.info("Employee {} ({}) deleted by user {} — {} kartoni, {} archived shifts, linked account {}",
                employeeId, employee.getFullName(), currentUserService.getCurrentUserId(),
                preview.kartoni(), preview.archivedShifts(),
                preview.linkedUsername() != null ? preview.linkedUsername() : "none");
    }

    // ── Helpers ──────────────────────────────────────────────────────────────

    private Employee requireEmployee(Long id) {
        return employeeRepository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Radnik nije pronađen (id: " + id + ")."));
    }

    private void verifyPassword(String password) {
        String username = SecurityContextHolder.getContext().getAuthentication().getName();
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new EntityNotFoundException("Prijavljeni korisnik nije pronađen."));
        if (password == null || !passwordEncoder.matches(password, user.getPasswordHash())) {
            throw new WrongPasswordException("Wrong password");
        }
    }

    private long count(String sql, Long id) {
        return ((Number) entityManager.createNativeQuery(sql)
                .setParameter("id", id)
                .getSingleResult()).longValue();
    }

    private void exec(String sql, Long id) {
        entityManager.createNativeQuery(sql).setParameter("id", id).executeUpdate();
    }

    /** Serbian count agreement: 1 smena, 2–4 smene, 5+ smena (11–14 take the last form). */
    private static String plural(long n, String one, String few, String many) {
        long mod100 = n % 100;
        long mod10 = n % 10;
        if (mod10 == 1 && mod100 != 11) return one;
        if (mod10 >= 2 && mod10 <= 4 && (mod100 < 12 || mod100 > 14)) return few;
        return many;
    }
}
