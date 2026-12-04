package com.aleksandarparipovic.marel_app.auto_operation;

import com.aleksandarparipovic.marel_app.shift.Shift;
import com.aleksandarparipovic.marel_app.shift.ShiftRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The one answer to "which operations recur for this person, in which shift,
 * and when inside it" — the sibling of {@code ShiftBreakResolver}.
 *
 * <p>Resolution per (operation, shift): the assignment names the person; its
 * own window wins when it states one, otherwise the šifarnik default for that
 * exact shift, otherwise the every-shift default. An assignment for a specific
 * shift beats the person's every-shift assignment of the same operation. An
 * assignment whose window resolves to nothing (its default archived since) is
 * a configuration gap — the effective listing skips it, the writer says it out
 * loud.
 */
@Service
@RequiredArgsConstructor
public class AutoOperationResolver {

    private final EmployeeAutoOperationRepository repository;
    private final ShiftRepository shiftRepository;

    /** One resolved recurrence: this assignment, in this concrete shift, in this window. */
    public record ResolvedAutoOperation(EmployeeAutoOperation assignment, Shift shift,
                                        AutoOperationWindowSpec window) {}

    /**
     * Everything that recurs for this employee, expanded per ACTIVE shift —
     * what the "Nova smena" form offers to tick, keyed by concrete shift.
     */
    @Transactional(readOnly = true)
    public List<ResolvedAutoOperation> effectiveFor(Long employeeId) {
        List<EmployeeAutoOperation> assignments = repository.findLiveAssignments(employeeId);
        if (assignments.isEmpty()) {
            return List.of();
        }
        List<EmployeeAutoOperation> defaults = repository.findLiveDefaults();

        List<ResolvedAutoOperation> out = new ArrayList<>();
        for (Shift shift : shiftRepository.findByIsActiveTrueAndArchivedAtIsNullOrderByStartTimeAsc()) {
            // Per operation, the shift-specific assignment beats the every-shift one.
            Map<Long, EmployeeAutoOperation> byOperation = new HashMap<>();
            for (EmployeeAutoOperation a : assignments) {
                if (a.getShift() != null && !a.getShift().getId().equals(shift.getId())) {
                    continue;
                }
                EmployeeAutoOperation seen = byOperation.get(a.getOperation().getId());
                if (seen == null || (seen.getShift() == null && a.getShift() != null)) {
                    byOperation.put(a.getOperation().getId(), a);
                }
            }
            for (EmployeeAutoOperation a : byOperation.values()) {
                windowFor(a, shift.getId(), defaults)
                        .ifPresent(w -> out.add(new ResolvedAutoOperation(a, shift, w)));
            }
        }
        return out;
    }

    /** The window an assignment gets in a concrete shift, when one resolves. */
    @Transactional(readOnly = true)
    public Optional<AutoOperationWindowSpec> windowFor(EmployeeAutoOperation assignment, Long shiftId) {
        return windowFor(assignment, shiftId, repository.findLiveDefaults());
    }

    private Optional<AutoOperationWindowSpec> windowFor(EmployeeAutoOperation assignment, Long shiftId,
                                                        List<EmployeeAutoOperation> defaults) {
        if (assignment.getCoverage() != null) {
            return Optional.of(AutoOperationWindowSpec.from(assignment));
        }
        Long operationId = assignment.getOperation().getId();
        Optional<EmployeeAutoOperation> exact = defaults.stream()
                .filter(d -> d.getOperation().getId().equals(operationId))
                .filter(d -> d.getShift() != null && d.getShift().getId().equals(shiftId))
                .findFirst();
        Optional<EmployeeAutoOperation> everyShift = defaults.stream()
                .filter(d -> d.getOperation().getId().equals(operationId))
                .filter(d -> d.getShift() == null)
                .findFirst();
        return exact.or(() -> everyShift).map(AutoOperationWindowSpec::from);
    }
}
