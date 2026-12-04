package com.aleksandarparipovic.marel_app.work_shift;

import com.aleksandarparipovic.marel_app.auto_operation.AutoOperationResolver;
import com.aleksandarparipovic.marel_app.auto_operation.AutoOperationWindowSpec;
import com.aleksandarparipovic.marel_app.auto_operation.EmployeeAutoOperation;
import com.aleksandarparipovic.marel_app.auto_operation.EmployeeAutoOperationRepository;
import com.aleksandarparipovic.marel_app.operation.Operation;
import com.aleksandarparipovic.marel_app.utils.dates.DateUtil;
import com.aleksandarparipovic.marel_app.utils.dto.StartEndResult;
import com.aleksandarparipovic.marel_app.work_log.WorkLog;
import com.aleksandarparipovic.marel_app.work_log.repository.WorkLogRepository;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * The logs a shift's AUTOMATIC operations are drawn with — one per ticked
 * assignment. The sibling of {@link BreakLogWriter}, and the same stance
 * throughout: written only when the form asked, idempotent per operation,
 * quantity 0, the operation's own SOURCE category (the recalculation derives
 * the effective one — nothing here decides pay), and missing configuration
 * reported out loud in Serbian rather than drawing nothing quietly.
 *
 * <p>The window is a RULE over the shift's ACTUAL interval — "the last 15
 * minutes" of whatever hours this person's shift really got, trimmed shifts
 * included — so a SHIFT_END/SHIFT_START window is clamped to the shift and a
 * FIXED window that does not fit is skipped with a warning, exactly as a
 * break that no longer fits is.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class AutoOperationLogWriter {

    private static final ZoneId ZONE = ZoneId.of("Europe/Belgrade");
    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");

    private final EmployeeAutoOperationRepository autoOperationRepository;
    private final AutoOperationResolver resolver;
    private final WorkLogRepository workLogRepository;
    private final DateUtil dateUtil;

    /**
     * Ensures the shift carries a log for each TICKED assignment, and hands
     * back the newly written ones.
     *
     * @throws EntityNotFoundException when an id is not this employee's live
     *         assignment — a stale form, said plainly.
     * @throws IllegalStateException when a ticked assignment has no window to
     *         resolve (its default archived since) or does not hold in this
     *         shift — configuration gaps a person must fix.
     */
    public List<WorkLog> ensureAutoOperationLogs(WorkShift shift, List<Long> assignmentIds) {
        List<WorkLog> written = new ArrayList<>();
        List<WorkLog> existing = workLogRepository.findActiveLogsWithRefsForShift(shift.getId());

        for (Long assignmentId : assignmentIds.stream().distinct().toList()) {
            EmployeeAutoOperation assignment = autoOperationRepository.findById(assignmentId)
                    .filter(a -> a.getArchivedAt() == null)
                    .filter(a -> a.getEmployee() != null
                            && a.getEmployee().getId().equals(shift.getEmployee().getId()))
                    .orElseThrow(() -> new EntityNotFoundException(
                            "Automatska operacija nije dodeljena ovom radniku (id: " + assignmentId + ")."));

            Operation operation = assignment.getOperation();
            if (assignment.getShift() != null
                    && !assignment.getShift().getId().equals(shift.getShift().getId())) {
                throw new IllegalStateException("Operacija „" + operation.getOpName()
                        + "“ je dodeljena samo za smenu " + assignment.getShift().getShiftCode()
                        + ", a kreira se smena " + shift.getShift().getShiftCode() + ".");
            }

            AutoOperationWindowSpec spec = resolver.windowFor(assignment, shift.getShift().getId())
                    .orElseThrow(() -> new IllegalStateException(
                            "Operacija „" + operation.getOpName() + "“ nema definisano vreme — unesite ga u"
                                    + " šifarniku Automatske operacije ili na stranici radnika."));

            Interval window = place(spec, shift, operation);
            if (window == null) {
                continue;
            }

            // A live log on the same operation overlapping the window — the
            // same one written earlier, or one somebody moved by hand —
            // already draws it; asking twice draws nothing twice.
            boolean covered = existing.stream().anyMatch(wl ->
                    wl.getOperation() != null
                            && operation.getId().equals(wl.getOperation().getId())
                            && wl.getStartAt().isBefore(window.end())
                            && wl.getEndAt().isAfter(window.start()));
            if (covered) {
                continue;
            }

            WorkLog saved = workLogRepository.save(WorkLog.builder()
                    .workShift(shift)
                    .operation(operation)
                    .workCode(operation.getWorkCodeCategory())
                    .startAt(window.start())
                    .endAt(window.end())
                    .quantity(0)
                    .scrap(0)
                    .isActive(true)
                    .normMultiplierSnapshot(BigDecimal.valueOf(
                            operation.getWorkCodeCategory().getNormMultiplier() == null
                                    ? 0d : operation.getWorkCodeCategory().getNormMultiplier()))
                    .build());
            existing.add(saved);
            written.add(saved);
            log.debug("Auto-operation {} log {} written on shift {} ({}–{})",
                    operation.getOpName(), saved.getId(), shift.getId(), window.start(), window.end());
        }
        return written;
    }

    private record Interval(OffsetDateTime start, OffsetDateTime end) {}

    /** The rule applied to the shift's actual interval; null = does not fit, skipped. */
    private Interval place(AutoOperationWindowSpec spec, WorkShift shift, Operation operation) {
        OffsetDateTime shiftStart = shift.getStartAt();
        OffsetDateTime shiftEnd = shift.getEndAt();

        switch (spec.coverage()) {
            case FULL_SHIFT -> {
                return new Interval(shiftStart, shiftEnd);
            }
            case SHIFT_END -> {
                OffsetDateTime start = shiftEnd.minusMinutes(spec.durationMin());
                return interval(start.isBefore(shiftStart) ? shiftStart : start, shiftEnd);
            }
            case SHIFT_START -> {
                OffsetDateTime end = shiftStart.plusMinutes(spec.durationMin());
                return interval(shiftStart, end.isAfter(shiftEnd) ? shiftEnd : end);
            }
            case FIXED -> {
                // Anchored to the shift's window, not the calendar date —
                // shift III's 02:00 belongs to the morning after the work date.
                StartEndResult time = dateUtil.buildStartEnd(
                        shift.getWorkDate(),
                        spec.startTime().format(HH_MM),
                        spec.endTime().format(HH_MM),
                        shiftStart, shiftEnd, ZONE);
                if (time.start().isBefore(shiftStart) || time.end().isAfter(shiftEnd)) {
                    log.warn("Auto-operation {} ({}–{}) does not fit shift {} ({}–{}); not drawn",
                            operation.getOpName(), spec.startTime(), spec.endTime(),
                            shift.getId(), shiftStart, shiftEnd);
                    return null;
                }
                return interval(time.start(), time.end());
            }
        }
        return null;
    }

    private static Interval interval(OffsetDateTime start, OffsetDateTime end) {
        // chk_work_logs_duration_min wants at least a minute; a window clamped
        // to nothing is not drawn.
        return end.isAfter(start) ? new Interval(start, end) : null;
    }
}
