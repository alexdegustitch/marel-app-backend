package com.aleksandarparipovic.marel_app.auto_operation;

import com.aleksandarparipovic.marel_app.auth.CurrentUserService;
import com.aleksandarparipovic.marel_app.auto_operation.dto.EffectiveAutoOperationDto;
import com.aleksandarparipovic.marel_app.auto_operation.dto.EmployeeAutoOperationDto;
import com.aleksandarparipovic.marel_app.auto_operation.dto.UpsertEmployeeAutoOperationRequest;
import com.aleksandarparipovic.marel_app.common.ConflictException;
import com.aleksandarparipovic.marel_app.display_name.DisplayNameService;
import com.aleksandarparipovic.marel_app.employee.Employee;
import com.aleksandarparipovic.marel_app.employee.repository.EmployeeRepository;
import com.aleksandarparipovic.marel_app.operation.Operation;
import com.aleksandarparipovic.marel_app.shift.Shift;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * A person's automatic operations — the ASSIGNMENTS (employee set). Which
 * operations exist and what their default windows are is the šifarnik's
 * business, {@link AutoOperationAdminService}; here somebody is given one,
 * with the default's window or their own.
 *
 * <p>NOTHING HERE REWRITES A KARTON ROW ALREADY WRITTEN — a changed assignment
 * reaches only logs drawn after the change.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class EmployeeAutoOperationService {

    private final EmployeeAutoOperationRepository repository;
    private final EmployeeRepository employeeRepository;
    private final AutoOperationAdminService adminService;
    private final AutoOperationResolver resolver;
    private final CurrentUserService currentUserService;
    private final DisplayNameService displayNames;

    /** This employee's live assignments, each with the window that governs it. */
    @Transactional(readOnly = true)
    public List<EmployeeAutoOperationDto> list(Long employeeId) {
        return repository.findLiveAssignments(employeeId).stream()
                .map(this::toDto)
                .toList();
    }

    /** What the "Nova smena" form offers to tick, expanded per active shift. */
    @Transactional(readOnly = true)
    public List<EffectiveAutoOperationDto> effective(Long employeeId) {
        return resolver.effectiveFor(employeeId).stream()
                .map(EffectiveAutoOperationDto::from)
                .map(dto -> dto.withOperationName(
                        displayNames.operationName(dto.operationId(), dto.operationName())))
                .toList();
    }

    @Transactional
    public EmployeeAutoOperationDto create(Long employeeId, UpsertEmployeeAutoOperationRequest request) {
        Employee employee = employeeRepository.findById(employeeId)
                .orElseThrow(() -> new EntityNotFoundException("Zaposleni ne postoji: " + employeeId));
        EmployeeAutoOperation row = build(new EmployeeAutoOperation(), request);
        row.setEmployee(employee);
        row.setCreatedBy(currentUserService.getCurrentUserId());

        repository.findLiveRule(row.getOperation().getId(), request.getShiftId(), employeeId)
                .ifPresent(other -> { throw occupied(other); });

        EmployeeAutoOperation saved = repository.saveAndFlush(row);
        log.debug("Employee {} assigned auto-operation {} ({})",
                employeeId, saved.getOperation().getOpName(),
                saved.getCoverage() != null ? saved.getCoverage() : "inherits default");
        return toDto(saved);
    }

    @Transactional
    public EmployeeAutoOperationDto update(Long employeeId, Long assignmentId,
                                           UpsertEmployeeAutoOperationRequest request) {
        EmployeeAutoOperation row = requireAssignment(employeeId, assignmentId);
        build(row, request);
        repository.findLiveRule(row.getOperation().getId(), request.getShiftId(), employeeId)
                .filter(other -> !other.getId().equals(row.getId()))
                .ifPresent(other -> { throw occupied(other); });
        return toDto(repository.saveAndFlush(row));
    }

    /** Withdraw an assignment — the operation stops being drawn for this person. */
    @Transactional
    public void archive(Long employeeId, Long assignmentId) {
        EmployeeAutoOperation row = requireAssignment(employeeId, assignmentId);
        row.setArchivedAt(OffsetDateTime.now());
        row.setArchivedBy(currentUserService.getCurrentUserId());
        repository.save(row);
    }

    /**
     * The shared shape of create and update: the operation (standalone, live),
     * the shift scope, and the window — the person's own when stated, the
     * default's otherwise, in which case a default to inherit must exist.
     */
    private EmployeeAutoOperation build(EmployeeAutoOperation row, UpsertEmployeeAutoOperationRequest request) {
        Operation operation = adminService.requireStandaloneOperation(request.getOperationId());
        Shift shift = adminService.optionalShift(request.getShiftId());
        row.setOperation(operation);
        row.setShift(shift);

        if (request.getCoverage() != null && !request.getCoverage().isBlank()) {
            AutoOperationWindowSpec spec = AutoOperationAdminService.spec(request.getCoverage(),
                    request.getDurationMin(), request.getStartTime(), request.getEndTime());
            row.setCoverage(spec.coverage());
            row.setDurationMin(spec.durationMin());
            row.setStartTime(spec.startTime());
            row.setEndTime(spec.endTime());
        } else {
            row.setCoverage(null);
            row.setDurationMin(null);
            row.setStartTime(null);
            row.setEndTime(null);
            // An every-shift assignment may lean on per-shift defaults: it is
            // covered when ANY live default of the operation reaches its scope.
            boolean covered = repository.findLiveDefaults().stream()
                    .filter(d -> d.getOperation().getId().equals(operation.getId()))
                    .anyMatch(d -> request.getShiftId() == null
                            || d.getShift() == null
                            || d.getShift().getId().equals(request.getShiftId()));
            if (!covered) {
                throw new IllegalArgumentException(
                        "Operacija „" + operation.getOpName() + "“ nema podrazumevanu definiciju"
                                + (shift != null ? " za smenu " + shift.getShiftCode() : "")
                                + " — unesite je u šifarniku Automatske operacije, ili zadajte vreme ovde.");
            }
        }
        row.setNote(AutoOperationAdminService.trimmed(request.getNote()));
        return row;
    }

    private EmployeeAutoOperation requireAssignment(Long employeeId, Long assignmentId) {
        EmployeeAutoOperation row = repository.findById(assignmentId)
                .orElseThrow(() -> new EntityNotFoundException("Dodela ne postoji: " + assignmentId));
        if (row.getEmployee() == null || !row.getEmployee().getId().equals(employeeId)) {
            throw new EntityNotFoundException("Dodela ne postoji: " + assignmentId);
        }
        if (row.getArchivedAt() != null) {
            throw new ConflictException("Dodela je već uklonjena.");
        }
        return row;
    }

    private ConflictException occupied(EmployeeAutoOperation other) {
        return new ConflictException("Radnik već ima operaciju „" + other.getOperation().getOpName()
                + "“ za " + (other.getShift() != null ? "smenu " + other.getShift().getShiftCode() : "sve smene")
                + ".");
    }

    private EmployeeAutoOperationDto toDto(EmployeeAutoOperation row) {
        EmployeeAutoOperationDto dto = EmployeeAutoOperationDto.from(row,
                resolver.windowFor(row, row.getShift() != null ? row.getShift().getId() : null)
                        .orElse(null));
        return dto.withOperationName(displayNames.operationName(dto.operationId(), dto.operationName()));
    }
}
