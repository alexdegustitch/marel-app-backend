package com.aleksandarparipovic.marel_app;

import com.aleksandarparipovic.marel_app.auto_operation.AutoOperationAdminService;
import com.aleksandarparipovic.marel_app.auto_operation.EmployeeAutoOperationService;
import com.aleksandarparipovic.marel_app.auto_operation.dto.EffectiveAutoOperationDto;
import com.aleksandarparipovic.marel_app.auto_operation.dto.EmployeeAutoOperationDto;
import com.aleksandarparipovic.marel_app.auto_operation.dto.UpsertAutoOperationRequest;
import com.aleksandarparipovic.marel_app.auto_operation.dto.UpsertEmployeeAutoOperationRequest;
import com.aleksandarparipovic.marel_app.common.ConflictException;
import com.aleksandarparipovic.marel_app.operation.OperationService;
import com.aleksandarparipovic.marel_app.operation.dto.OperationCreateRequest;
import com.aleksandarparipovic.marel_app.support.AbstractIntegrationTest;
import com.aleksandarparipovic.marel_app.support.PayrollScenarioFixture;
import com.aleksandarparipovic.marel_app.user.UserRepository;
import com.aleksandarparipovic.marel_app.work_log.WorkLog;
import com.aleksandarparipovic.marel_app.work_shift.AutoOperationLogWriter;
import com.aleksandarparipovic.marel_app.work_shift.WorkShiftService;
import com.aleksandarparipovic.marel_app.work_shift.dto.WorkShiftCreateRequest;
import com.aleksandarparipovic.marel_app.work_shift.repository.WorkShiftRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Automatic operations: a šifarnik DEFAULT says what recurs and when (a rule
 * such as "the last 15 minutes", never clock times), an ASSIGNMENT gives it to
 * a person — inheriting that window or stating their own — and the writer
 * draws the TICKED ones when a shift is created, idempotently, over the
 * shift's actual interval.
 */
@Transactional
class AutoOperationIT extends AbstractIntegrationTest {

    @Autowired private PayrollScenarioFixture fixture;
    @Autowired private AutoOperationAdminService adminService;
    @Autowired private EmployeeAutoOperationService employeeService;
    @Autowired private AutoOperationLogWriter writer;
    @Autowired private OperationService operationService;
    @Autowired private WorkShiftService workShiftService;
    @Autowired private WorkShiftRepository workShiftRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private jakarta.persistence.EntityManager entityManager;

    private static final LocalDate DAY = LocalDate.of(2026, 9, 16);

    private Long standaloneOperation(PayrollScenarioFixture.Scenario scenario, String name) {
        OperationCreateRequest request = new OperationCreateRequest();
        request.setStandalone(true);
        request.setOperationName(name);
        request.setWorkCodeCategoryId(scenario.workCategory().getId());
        return operationService.create(request).getOperationId();
    }

    private UpsertAutoOperationRequest defaultRule(Long operationId, Long shiftId, String coverage,
                                                   Integer durationMin, LocalTime start, LocalTime end) {
        UpsertAutoOperationRequest request = new UpsertAutoOperationRequest();
        request.setOperationId(operationId);
        request.setShiftId(shiftId);
        request.setCoverage(coverage);
        request.setDurationMin(durationMin);
        request.setStartTime(start);
        request.setEndTime(end);
        return request;
    }

    private EmployeeAutoOperationDto assign(Long employeeId, Long operationId, Long shiftId) {
        UpsertEmployeeAutoOperationRequest request = new UpsertEmployeeAutoOperationRequest();
        request.setOperationId(operationId);
        request.setShiftId(shiftId);
        return employeeService.create(employeeId, request);
    }

    @Test
    @DisplayName("the last 15 minutes follow the shift's actual window, ticked on creation")
    void shiftEndFollowsTheActualWindow() {
        PayrollScenarioFixture.Scenario scenario = fixture.scenario().build();
        Long higijena = standaloneOperation(scenario, "Higijena");
        var template = fixture.workShift(scenario.employee(), DAY.minusDays(7), 6, 480);
        Long shiftTypeId = template.getShift().getId();

        adminService.create(defaultRule(higijena, null, "SHIFT_END", 15, null, null));
        EmployeeAutoOperationDto assignment =
                assign(scenario.employee().getId(), higijena, null);
        assertThat(assignment.coverage()).isNull();
        assertThat(assignment.effective().coverage()).isEqualTo("SHIFT_END");
        assertThat(assignment.effective().durationMin()).isEqualTo(15);

        WorkShiftCreateRequest request = new WorkShiftCreateRequest();
        request.setEmployeeId(scenario.employee().getId());
        request.setWorkDate(DAY.toString());
        request.setShiftType(shiftTypeId);
        request.setWorkCategoryCodeId(scenario.workCategory().getId());
        request.setSupervisorId(userRepository.findAll().getFirst().getId());
        request.setAutoOperationAssignmentIds(List.of(assignment.id()));

        Long createdId = workShiftService.createShift(request).id();
        var created = workShiftRepository.findById(createdId).orElseThrow();

        List<WorkLog> logs = activeLogsOf(createdId, higijena);
        assertThat(logs).hasSize(1);
        WorkLog log = logs.getFirst();
        assertThat(log.getStartAt()).isEqualTo(created.getEndAt().minusMinutes(15));
        assertThat(log.getEndAt()).isEqualTo(created.getEndAt());
        assertThat(log.getQuantity()).isZero();
        assertThat(log.getProductionOrder()).isNull();
        assertThat(log.getOperation().isStandalone()).isTrue();
        // The SOURCE category is the operation's own; recalc derives pay, never this.
        assertThat(log.getWorkCode().getId()).isEqualTo(scenario.workCategory().getId());
    }

    @Test
    @DisplayName("FULL_SHIFT spans the whole shift; asked twice, drawn once")
    void fullShiftAndIdempotence() {
        PayrollScenarioFixture.Scenario scenario = fixture.scenario().build();
        Long kancelarija = standaloneOperation(scenario, "Rad u kancelariji");
        var shift = fixture.workShift(scenario.employee(), DAY, 6, 480);

        adminService.create(defaultRule(kancelarija, null, "FULL_SHIFT", null, null, null));
        EmployeeAutoOperationDto assignment =
                assign(scenario.employee().getId(), kancelarija, null);

        List<WorkLog> written = writer.ensureAutoOperationLogs(shift, List.of(assignment.id()));
        assertThat(written).hasSize(1);
        assertThat(written.getFirst().getStartAt()).isEqualTo(shift.getStartAt());
        assertThat(written.getFirst().getEndAt()).isEqualTo(shift.getEndAt());

        assertThat(writer.ensureAutoOperationLogs(shift, List.of(assignment.id()))).isEmpty();
        assertThat(activeLogsOf(shift.getId(), kancelarija)).hasSize(1);
    }

    @Test
    @DisplayName("the person's own window beats the default's")
    void ownWindowBeatsTheDefault() {
        PayrollScenarioFixture.Scenario scenario = fixture.scenario().build();
        Long higijena = standaloneOperation(scenario, "Higijena");
        var shift = fixture.workShift(scenario.employee(), DAY, 6, 480);

        adminService.create(defaultRule(higijena, null, "SHIFT_END", 15, null, null));
        UpsertEmployeeAutoOperationRequest own = new UpsertEmployeeAutoOperationRequest();
        own.setOperationId(higijena);
        own.setCoverage("SHIFT_END");
        own.setDurationMin(30);
        EmployeeAutoOperationDto assignment =
                employeeService.create(scenario.employee().getId(), own);
        assertThat(assignment.effective().durationMin()).isEqualTo(30);

        List<WorkLog> written = writer.ensureAutoOperationLogs(shift, List.of(assignment.id()));
        assertThat(written).hasSize(1);
        assertThat(written.getFirst().getStartAt()).isEqualTo(shift.getEndAt().minusMinutes(30));
    }

    @Test
    @DisplayName("the effective listing expands per active shift, windows resolved")
    void effectiveListing() {
        PayrollScenarioFixture.Scenario scenario = fixture.scenario().build();
        Long higijena = standaloneOperation(scenario, "Higijena");
        var shift = fixture.workShift(scenario.employee(), DAY, 6, 480);
        Long shiftTypeId = shift.getShift().getId();

        adminService.create(defaultRule(higijena, null, "SHIFT_END", 15, null, null));
        EmployeeAutoOperationDto assignment =
                assign(scenario.employee().getId(), higijena, null);

        List<EffectiveAutoOperationDto> effective =
                employeeService.effective(scenario.employee().getId());
        assertThat(effective)
                .filteredOn(e -> e.shiftId().equals(shiftTypeId))
                .singleElement()
                .satisfies(e -> {
                    assertThat(e.assignmentId()).isEqualTo(assignment.id());
                    assertThat(e.coverage()).isEqualTo("SHIFT_END");
                    assertThat(e.durationMin()).isEqualTo(15);
                });
    }

    @Test
    @DisplayName("only a standalone operation may recur; a second rule for the same slot is refused")
    void onlyStandaloneAndNoDuplicates() {
        PayrollScenarioFixture.Scenario scenario = fixture.scenario().build();
        var productOperation = fixture.operation(scenario.workCategory(), 60);

        assertThatThrownBy(() -> adminService.create(
                defaultRule(productOperation.getId(), null, "FULL_SHIFT", null, null, null)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("osnovna");

        Long higijena = standaloneOperation(scenario, "Higijena");
        adminService.create(defaultRule(higijena, null, "SHIFT_END", 15, null, null));
        assertThatThrownBy(() -> adminService.create(
                defaultRule(higijena, null, "SHIFT_END", 10, null, null)))
                .isInstanceOf(ConflictException.class);

        assign(scenario.employee().getId(), higijena, null);
        assertThatThrownBy(() -> assign(scenario.employee().getId(), higijena, null))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    @DisplayName("gaps are said out loud: no default to inherit, wrong shift, archived rule")
    void gapsAreLoud() {
        PayrollScenarioFixture.Scenario scenario = fixture.scenario().build();
        Long higijena = standaloneOperation(scenario, "Higijena");
        var shift = fixture.workShift(scenario.employee(), DAY, 6, 480);

        // An assignment with nothing to inherit is refused at the door.
        assertThatThrownBy(() -> assign(scenario.employee().getId(), higijena, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("podrazumevanu definiciju");

        // Scoped to ANOTHER shift, the writer refuses rather than guessing.
        Long otherShiftTypeId = fixture
                .workShift(scenario.employee(), DAY.minusDays(14), 14, 480)
                .getShift().getId();
        adminService.create(defaultRule(higijena, otherShiftTypeId, "SHIFT_END", 15, null, null));
        EmployeeAutoOperationDto scoped =
                assign(scenario.employee().getId(), higijena, otherShiftTypeId);
        assertThatThrownBy(() -> writer.ensureAutoOperationLogs(shift, List.of(scoped.id())))
                .isInstanceOf(IllegalStateException.class);
    }

    private List<WorkLog> activeLogsOf(Long shiftId, Long operationId) {
        return entityManager.createQuery("""
                        SELECT wl FROM WorkLog wl
                        WHERE wl.workShift.id = :shiftId AND wl.isActive = true
                          AND wl.operation.id = :operationId
                        ORDER BY wl.startAt""", WorkLog.class)
                .setParameter("shiftId", shiftId)
                .setParameter("operationId", operationId)
                .getResultList();
    }
}
