package com.aleksandarparipovic.marel_app.auto_operation;

import com.aleksandarparipovic.marel_app.auth.CurrentUserService;
import com.aleksandarparipovic.marel_app.auth.PasswordConfirmationService;
import com.aleksandarparipovic.marel_app.common.ConflictException;
import com.aleksandarparipovic.marel_app.auto_operation.dto.AutoOperationAdminDto;
import com.aleksandarparipovic.marel_app.auto_operation.dto.UpsertAutoOperationRequest;
import com.aleksandarparipovic.marel_app.display_name.DisplayNameService;
import com.aleksandarparipovic.marel_app.operation.Operation;
import com.aleksandarparipovic.marel_app.operation.repository.OperationRepository;
import com.aleksandarparipovic.marel_app.shift.Shift;
import com.aleksandarparipovic.marel_app.shift.ShiftRepository;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * The šifarnik's administration of automatic operations — the DEFAULT rows
 * (employee NULL): what recurs, in which shift, in which window. Assignments
 * to a person are the employee page's business, {@link EmployeeAutoOperationService}.
 *
 * <p>No versioning here, unlike the dated šifarnici beside it: the rule acts
 * only at shift creation, the written logs are the history, and audit_logs
 * records who changed what. Archiving (password-signed, like every šifarnik)
 * retires a rule; assignments leaning on it lose their window and the screens
 * say so rather than drawing nothing quietly.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class AutoOperationAdminService {

    private final EmployeeAutoOperationRepository repository;
    private final OperationRepository operationRepository;
    private final ShiftRepository shiftRepository;
    private final CurrentUserService currentUserService;
    private final PasswordConfirmationService passwordConfirmation;
    private final DisplayNameService displayNames;

    @Transactional(readOnly = true)
    public List<AutoOperationAdminDto> listAll() {
        return repository.findDefaults().stream()
                .map(this::toDto)
                .toList();
    }

    @Transactional
    public AutoOperationAdminDto create(UpsertAutoOperationRequest request) {
        Operation operation = requireStandaloneOperation(request.getOperationId());
        Shift shift = optionalShift(request.getShiftId());
        AutoOperationWindowSpec spec = spec(request.getCoverage(),
                request.getDurationMin(), request.getStartTime(), request.getEndTime());
        requireFreeSlot(operation.getId(), request.getShiftId(), null);

        EmployeeAutoOperation saved = repository.saveAndFlush(EmployeeAutoOperation.builder()
                .operation(operation)
                .shift(shift)
                .coverage(spec.coverage())
                .durationMin(spec.durationMin())
                .startTime(spec.startTime())
                .endTime(spec.endTime())
                .note(trimmed(request.getNote()))
                .createdBy(currentUserService.getCurrentUserId())
                .build());

        log.info("Auto-operation default created: {} in shift {} ({})",
                operation.getOpName(), shift != null ? shift.getShiftCode() : "ALL", spec.coverage());
        return toDto(saved);
    }

    @Transactional
    public AutoOperationAdminDto update(Long id, UpsertAutoOperationRequest request) {
        EmployeeAutoOperation row = requireDefault(id);
        if (row.getArchivedAt() != null) {
            throw new ConflictException("Arhivirano pravilo se ne menja — prvo ga vratite.");
        }

        Operation operation = requireStandaloneOperation(request.getOperationId());
        Shift shift = optionalShift(request.getShiftId());
        AutoOperationWindowSpec spec = spec(request.getCoverage(),
                request.getDurationMin(), request.getStartTime(), request.getEndTime());
        repository.findLiveRule(operation.getId(), request.getShiftId(), null)
                .filter(other -> !other.getId().equals(row.getId()))
                .ifPresent(other -> { throw occupied(other); });

        row.setOperation(operation);
        row.setShift(shift);
        row.setCoverage(spec.coverage());
        row.setDurationMin(spec.durationMin());
        row.setStartTime(spec.startTime());
        row.setEndTime(spec.endTime());
        row.setNote(trimmed(request.getNote()));
        return toDto(repository.saveAndFlush(row));
    }

    // The operation's name travels to the screen, so the viewer's role name applies.
    private AutoOperationAdminDto toDto(EmployeeAutoOperation row) {
        AutoOperationAdminDto dto = AutoOperationAdminDto.from(row);
        return dto.withOperationName(displayNames.operationName(dto.operationId(), dto.operationName()));
    }

    /** Archive, signed with the caller's re-typed password. */
    @Transactional
    public void archive(Long id, String password, Authentication authentication) {
        passwordConfirmation.confirm(authentication, password);
        EmployeeAutoOperation row = requireDefault(id);
        row.setArchivedAt(OffsetDateTime.now());
        row.setArchivedBy(currentUserService.getCurrentUserId());
        repository.save(row);
    }

    @Transactional
    public void restore(Long id) {
        EmployeeAutoOperation row = requireDefault(id);
        if (row.getArchivedAt() == null) {
            return;
        }
        // The slot may have been reoccupied while this row sat archived; a
        // silent constraint violation would read as a broken screen.
        requireFreeSlot(row.getOperation().getId(),
                row.getShift() != null ? row.getShift().getId() : null, row.getId());
        row.setArchivedAt(null);
        row.setArchivedBy(null);
        repository.save(row);
    }

    private EmployeeAutoOperation requireDefault(Long id) {
        EmployeeAutoOperation row = repository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Pravilo ne postoji: " + id));
        if (row.getEmployee() != null) {
            // The šifarnik door administers defaults only.
            throw new EntityNotFoundException("Pravilo ne postoji: " + id);
        }
        return row;
    }

    private void requireFreeSlot(Long operationId, Long shiftId, Long ownId) {
        repository.findLiveRule(operationId, shiftId, null)
                .filter(other -> ownId == null || !other.getId().equals(ownId))
                .ifPresent(other -> { throw occupied(other); });
    }

    private ConflictException occupied(EmployeeAutoOperation other) {
        return new ConflictException("Za operaciju „" + other.getOperation().getOpName()
                + "“ već postoji pravilo za "
                + (other.getShift() != null ? "smenu " + other.getShift().getShiftCode() : "sve smene")
                + ".");
    }

    /**
     * Standalone only — an operation with a product carries an order, a
     * quantity and a norm, none of which an automatic row can answer for. The
     * same boundary the Pauza draws.
     */
    Operation requireStandaloneOperation(Long operationId) {
        Operation operation = operationRepository.findById(operationId)
                .orElseThrow(() -> new EntityNotFoundException("Operacija ne postoji: " + operationId));
        if (!operation.isStandalone()) {
            throw new IllegalArgumentException(
                    "Automatska može biti samo osnovna operacija (bez proizvoda i norme).");
        }
        if (!operation.isActive() || operation.getArchivedAt() != null) {
            throw new ConflictException(
                    "Operacija „" + operation.getOpName() + "“ je arhivirana — vratite je pre dodele.");
        }
        return operation;
    }

    Shift optionalShift(Long shiftId) {
        if (shiftId == null) {
            return null;
        }
        return shiftRepository.findById(shiftId)
                .orElseThrow(() -> new EntityNotFoundException("Smena ne postoji: " + shiftId));
    }

    static AutoOperationWindowSpec spec(String coverage, Integer durationMin,
                                        java.time.LocalTime startTime, java.time.LocalTime endTime) {
        AutoOperationCoverage parsed;
        try {
            parsed = AutoOperationCoverage.valueOf(coverage.trim());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(
                    "Pokrivenost mora biti FULL_SHIFT (cela smena), SHIFT_END (poslednjih N minuta), "
                            + "SHIFT_START (prvih N minuta) ili FIXED (od–do).");
        }
        AutoOperationWindowSpec spec = new AutoOperationWindowSpec(parsed, durationMin, startTime, endTime);
        spec.validate();
        return spec;
    }

    static String trimmed(String note) {
        return note == null || note.isBlank() ? null : note.trim();
    }
}
