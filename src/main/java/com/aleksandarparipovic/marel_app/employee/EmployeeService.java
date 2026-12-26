package com.aleksandarparipovic.marel_app.employee;

import com.aleksandarparipovic.marel_app.archive_event.ArchiveEntityType;
import com.aleksandarparipovic.marel_app.archive_event.ArchiveEvent;
import com.aleksandarparipovic.marel_app.archive_event.ArchiveEventService;
import com.aleksandarparipovic.marel_app.bonus.BonusCategory;
import com.aleksandarparipovic.marel_app.compensation_scheme.CompensationScheme;
import com.aleksandarparipovic.marel_app.compensation_scheme.CompensationSchemeRepository;
import com.aleksandarparipovic.marel_app.compensation_scheme.MonthlyBonusPolicy;
import com.aleksandarparipovic.marel_app.department_head.EmployeeRowEnricher;
import com.aleksandarparipovic.marel_app.department_head.DepartmentHeadPeriod;
import com.aleksandarparipovic.marel_app.department_head.DepartmentHeadPeriodRepository;
import com.aleksandarparipovic.marel_app.shift.Shift;
import com.aleksandarparipovic.marel_app.shift.ShiftRepository;
import com.aleksandarparipovic.marel_app.bonus.BonusCategoryRepository;
import com.aleksandarparipovic.marel_app.common.i18n.AppLocales;
import com.aleksandarparipovic.marel_app.employment_period.EmploymentPeriodService;
import com.aleksandarparipovic.marel_app.department.Department;
import com.aleksandarparipovic.marel_app.department.DepartmentRepository;
import com.aleksandarparipovic.marel_app.employee.dto.ArchiveEmployeeRequest;
import com.aleksandarparipovic.marel_app.employee.dto.EmployeeBasicInfoDto;
import com.aleksandarparipovic.marel_app.employee.dto.EmployeeCreateRequest;
import com.aleksandarparipovic.marel_app.employee.dto.EmployeeDetailDto;
import com.aleksandarparipovic.marel_app.employee.dto.EmployeeDirectorySummary;
import com.aleksandarparipovic.marel_app.employee.dto.EmployeeDto;
import com.aleksandarparipovic.marel_app.employee.dto.EmployeeEditRequest;
import com.aleksandarparipovic.marel_app.employee.dto.EmployeePatchRequest;
import com.aleksandarparipovic.marel_app.employee.repository.EmployeeRepository;
import com.aleksandarparipovic.marel_app.employee.specification.EmployeeSpecifications;
import com.aleksandarparipovic.marel_app.employee.view.EmployeeWithBonusView;
import com.aleksandarparipovic.marel_app.employee_bonus.EmployeeBonus;
import com.aleksandarparipovic.marel_app.employee_bonus.EmployeeBonusRepository;
import com.aleksandarparipovic.marel_app.auth.CurrentUserService;
import com.aleksandarparipovic.marel_app.employee_compensation_scheme_history.CompensationSchemeInitializer;
import com.aleksandarparipovic.marel_app.employee_payroll_value.EmployeePayrollValueCodes;
import com.aleksandarparipovic.marel_app.employee_payroll_value.EmployeePayrollValueService;
import com.aleksandarparipovic.marel_app.employee_record.EmployeeRecordService;
import com.aleksandarparipovic.marel_app.search.PageableBuilder;
import com.aleksandarparipovic.marel_app.search.SearchRequest;
import com.aleksandarparipovic.marel_app.payroll_run_item.PayrollRunItemRepository;
import com.aleksandarparipovic.marel_app.work_code.WorkCodeCategory;
import com.aleksandarparipovic.marel_app.work_code.repository.WorkCodeCategoryRepository;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Slf4j
public class EmployeeService {

    private final EmployeeRepository repository;
    private final ArchiveEventService archiveEventService;
    private final DepartmentRepository departmentRepository;
    private final BonusCategoryRepository bonusCategoryRepository;
    private final EmployeeBonusRepository employeeBonusRepository;
    private final EmployeeMapper mapper;
    private final WorkCodeCategoryRepository workCodeCategoryRepository;
    private final PayrollRunItemRepository payrollRunItemRepository;
    private final CompensationSchemeInitializer compensationSchemeInitializer;
    private final EmploymentPeriodService employmentPeriodService;
    private final EmployeePayrollValueService employeePayrollValueService;
    private final CurrentUserService currentUserService;
    private final CompensationSchemeRepository schemeRepository;
    private final MonthlyBonusPolicy monthlyBonusPolicy;
    private final DepartmentHeadPeriodRepository departmentHeadPeriodRepository;
    private final ShiftRepository shiftRepository;
    private final com.aleksandarparipovic.marel_app.recalc_queue.AffectedMonthsRecalculator employeeRowRecalculator;
    private final com.aleksandarparipovic.marel_app.employee_work_category.EmployeeWorkCategoryService employeeWorkCategoryService;
    private final EmployeeRowEnricher employeeRowEnricher;
    private final EmployeeRecordService employeeRecordService;

    private static final java.time.format.DateTimeFormatter SERBIAN_DATE =
            java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy.");

    /** The forms send "" for an emptied optional text field; store null instead. */
    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }


    public EmployeeBasicInfoDto getEmployeeById(Long employeeId){
        Employee employee = repository.findById(employeeId)
                .orElseThrow(()-> new EntityNotFoundException("Radnik nije pronađen."));

        return mapper.toBasicInfoDto(employee);
    }

    @Transactional
    public Employee create(Employee e) {
        if (repository.existsByEmployeeNo(e.getEmployeeNo()))
            throw new IllegalStateException("Employee number already exists");

        e.setId(null);
        return repository.save(e);
    }

    @Transactional
    public EmployeeWithBonusView  createEmployee(EmployeeCreateRequest request){
        // A fixed allowance needs its figure — 0 included, for a worker who lives
        // in the town and is not paid transport (owner, 2026-12-10). Checked
        // before anything is written, so a refusal leaves no half-made employee.
        boolean fixedTransport = "FIXED".equals(request.getTransportAllowanceMode());
        if (fixedTransport && request.getTransportAllowanceRsd() == null) {
            throw new IllegalArgumentException(
                    "Za fiksnu naknadu za prevoz unesite iznos (0 ako se prevoz ne plaća).");
        }

        String employeeNo = request.getEmployeeNo() == null ? null : request.getEmployeeNo().trim();
        assertEmployeeNoFree(employeeNo, null);

        Employee employee = new Employee();
        employee.setEmployeeNo(employeeNo);
        employee.setFirstName(request.getFirstName());
        employee.setLastName(request.getLastName());

        Department department = departmentRepository.findById(request.getDepartmentId())
                .orElseThrow(() -> new EntityNotFoundException("Odeljenje nije pronađeno."));

        employee.setDepartment(department);
        employee.setEmail(request.getEmail());
        // Only a fixed allowance has a figure; under AUTO a number here was
        // ignored by everything and only misled the list.
        employee.setTransportAllowanceRsd(fixedTransport ? request.getTransportAllowanceRsd() : null);
        if (request.getTransportAllowanceMode() != null) {
            employee.setTransportAllowanceMode(request.getTransportAllowanceMode());
        }
        employee.setEmploymentStartDate(request.getEmploymentStartDate());
        employee.setNotes(request.getNotes());
        employee.setMobilePhone(request.getMobilePhone());
        employee.setHourlyRate(request.getHourlyRate());
        employee.setBirthDate(request.getBirthDate());
        employee.setAddress(blankToNull(request.getAddress()));
        employee.setCity(blankToNull(request.getCity()));
        if (request.getNormGraceDays() != null) {
            employee.setNormGraceDays(request.getNormGraceDays());
        }
        employee.setPayrollTracked(!Boolean.FALSE.equals(request.getPayrollTracked()));
        if (request.getPreferredLocale() != null) {
            // Same check and same message as patchEmployee: isSupported (not a
            // case-sensitive set lookup), then store normalize()'s canonical
            // spelling so the column cannot collect casing variants.
            if (!AppLocales.isSupported(request.getPreferredLocale())) {
                throw new IllegalArgumentException(
                        "Nepodržan jezik: " + request.getPreferredLocale()
                                + ". Dozvoljeni su: " + String.join(", ", AppLocales.SUPPORTED) + ".");
            }
            employee.setPreferredLocale(AppLocales.normalize(request.getPreferredLocale()));
        }

        employee = repository.save(employee);

        // Every employee needs a compensation scheme from their first day, or the
        // first work log recorded for them is rejected and their first recalc job
        // fails. The scheme is now CHOSEN on the form rather than defaulted: it
        // decides which categories are usable and whether a performance bonus is
        // earned at all, so it is a payroll decision and the administrator makes
        // it explicitly.
        compensationSchemeInitializer.assignInitialScheme(employee, request.getCompensationSchemeId());

        // The first spell of employment, opened with the employee's own
        // norm_grace_days — the employee-level default (30) applies to the FIRST
        // period only; a later one defaults to zero, because a returning employee
        // serves no new probation unless somebody says so.
        employmentPeriodService.openFirstPeriod(employee);

        // Seed the rate history from the employee's FIRST DAY, not "this month".
        // createEmployee only wrote employees.hourly_rate, so a new employee had no
        // history period until an edit created one — and a starter hired mid-month
        // (or backdated) then had no rate in force on the 1st that payroll prices
        // their first month at, pricing worked days at zero. The employment start
        // date is the honest effective date: it is when this rate first applied.
        // The edit forms default to the current month instead, deliberately —
        // there a change is a RAISE, which applies forward, not from the hire date.
        recordHourlyRate(employee.getId(), employee.getHourlyRate(), employee.getEmploymentStartDate());

        // The transport choice on the form becomes the dated entitlement the
        // payroll reads. Until 2026-12-10 it was written to employees.* only,
        // which nothing in the calculation reads — so every new worker was paid
        // no transport at all, whatever the form said.
        recordInitialTransport(employee);

        // The bonus category is meaningful only under a scheme that pays the
        // MONTHLY bonus — its MONTHLY_BONUS line (MonthlyBonusPolicy), not
        // allows_performance_bonus: a foreign worker in montaža may have the
        // monthly bonus without the performance bonus (owner, 2026-12-14).
        // Under a scheme that does not pay it, the form disables the field and
        // sends nothing.
        //
        // Even under such a scheme it is OPTIONAL (owner's rule, 2026-12-09): the
        // scheme says the worker CAN earn a bonus, the category is what grants
        // one. A worker without a category gets no monthly bonus at all — not the
        // base and not the hours tier (MonthlyBonusCalculator).
        CompensationScheme chosenScheme = schemeRepository.findById(request.getCompensationSchemeId())
                .orElseThrow(() -> new EntityNotFoundException(
                        "Način obračuna ne postoji: " + request.getCompensationSchemeId()));
        // Asked for today: the category is opened today (startDate below).
        boolean bonusApplies = monthlyBonusPolicy.paysMonthlyBonus(chosenScheme.getId(), LocalDate.now());

        if (bonusApplies && request.getCategoryId() != null && request.getCategoryId() > 0) {
            BonusCategory category = bonusCategoryRepository.findById(request.getCategoryId())
                    .orElseThrow(() -> new EntityNotFoundException("Kategorija bonusa nije pronađena."));

            EmployeeBonus newBonus = new EmployeeBonus();
            newBonus.setEmployee(employee);
            newBonus.setBonusCategory(category);
            newBonus.setStartDate(LocalDate.now());

            employeeBonusRepository.save(newBonus);
        }

        employeeWorkCategoryService.openFirstPeriod(
                employee, request.getDefaultWorkCategoryId(), employee.getEmploymentStartDate());

        if (request.getDepartmentHead() != null) {
            openDepartmentHeadPeriod(employee, department,
                    request.getCompensationSchemeId(), request.getDepartmentHead());
        }

        /*
         * THE KARTON FOR THE MONTH THEY STARTED — ONLY WHEN THAT IS THIS MONTH.
         *
         * Until now a new employee had none until somebody pressed "Kreiraj
         * kartone" for that month or recorded their first shift — so between
         * being entered and being worked they were missing from the month they
         * belong to.
         *
         * The month is EMPLOYMENT START, not today, and it is opened ONLY when
         * employment start falls in the CURRENT month. Somebody entered in
         * advance, or backdated to an earlier month, opens nothing here: adding
         * one person to the register must not write into a month that is already
         * closed or has not begun. Those months are filled the way they always
         * were — "Kreiraj kartone" for the month, or the first shift recorded.
         *
         * Through getOrCreateMonthlyRecord, which does NOT publish
         * PayrollMonthInitEvent — deliberately, unlike the bulk creation.
         * Adding one person to the register must not initialise a whole month's
         * payroll as a side effect; that stays something somebody decides.
         *
         * Idempotent: the method reads before it writes, and
         * uq_employee_records_employee_start_date is behind it either way.
         */
        if (YearMonth.from(employee.getEmploymentStartDate()).equals(YearMonth.now())) {
            employeeRecordService.getOrCreateMonthlyRecord(
                    employee.getId(), employee.getEmploymentStartDate());
        }

        return employeeRowEnricher.enrich(repository.findEmployeeWithBonusById(employee.getId()))
                .orElseThrow(() -> new EntityNotFoundException("Radnik nije pronađen."));
    }

    /**
     * Make a newly created employee head of their own department.
     *
     * <p>Refused for a scheme that earns no performance bonus. That is the rule
     * the owner asked for — "only a standard worker can be head" — expressed
     * through {@code allows_performance_bonus} rather than by naming STANDARD,
     * FOREIGN_FIXED_COEFFICIENT and COMMERCIAL here: naming a scheme in Java is
     * what the business rules forbid (§10), and a scheme added tomorrow gets the
     * right answer with no code change.
     *
     * <p>Several heads of one department may coexist (V87); only the same
     * person twice over the same span is refused, by
     * {@code ex_dhp_no_self_overlap} — a check-then-insert here would be a
     * race two concurrent requests could both pass.
     */
    private void openDepartmentHeadPeriod(Employee employee,
                                          Department department,
                                          Long compensationSchemeId,
                                          EmployeeCreateRequest.DepartmentHeadOnCreate head) {

        CompensationScheme scheme = schemeRepository.findById(compensationSchemeId)
                .orElseThrow(() -> new EntityNotFoundException("Način obračuna ne postoji"));

        if (!Boolean.TRUE.equals(scheme.getAllowsPerformanceBonus())) {
            throw new IllegalStateException(
                    "Radnik na načinu obračuna \"" + scheme.getName()
                            + "\" ne može biti šef odeljenja.");
        }

        // One spell per shift: that is what a spell's shift means, and it lets
        // one of them end later without touching the others.
        if (head.getShiftIds() != null && !head.getShiftIds().isEmpty()) {
            new LinkedHashSet<>(head.getShiftIds())
                    .forEach(shiftId -> saveHeadPeriod(employee, department, shiftId, head));
        } else {
            saveHeadPeriod(employee, department, head.getShiftId(), head);
        }
    }

    /** {@code shiftId} null = head across all shifts. */
    private void saveHeadPeriod(Employee employee,
                                Department department,
                                Long shiftId,
                                EmployeeCreateRequest.DepartmentHeadOnCreate head) {

        Shift shift = shiftId == null ? null
                : shiftRepository.findById(shiftId)
                        .orElseThrow(() -> new EntityNotFoundException(
                                "Smena ne postoji: " + shiftId));

        departmentHeadPeriodRepository.save(DepartmentHeadPeriod.builder()
                .department(department)
                .employee(employee)
                .shift(shift)
                .validFrom(head.getValidFrom())
                .validTo(head.getValidTo())
                .note("Opened with the employee.")
                .build());
    }

    @Transactional(readOnly = true)
    public Page<EmployeeWithBonusView> search(SearchRequest state) {

        Specification<Employee> spec =
                EmployeeSpecifications.fromSearchRequest(state);

        Pageable pageable =
                PageableBuilder.from(state);

        return employeeRowEnricher.enrich(repository.searchWithBonus(spec, pageable));
    }

    /**
     * The figures the directory shows above its table, for the same filters
     * the table is showing. A scheme filter in the request is dropped on
     * purpose: the tiles say how many people are on EACH scheme, which is only
     * an answer if the question was not already narrowed to one of them.
     */
    @Transactional(readOnly = true)
    public EmployeeDirectorySummary directorySummary(SearchRequest request) {
        SearchRequest withoutScheme = new SearchRequest();
        withoutScheme.setGlobalSearch(request == null ? null : request.getGlobalSearch());
        if (request != null && request.getFilters() != null) {
            withoutScheme.setFilters(request.getFilters().stream()
                    .filter(f -> f == null || !"schemeCode".equals(f.getField()))
                    .toList());
        }
        Specification<Employee> spec = EmployeeSpecifications.fromSearchRequest(withoutScheme);
        return repository.directorySummary(spec, LocalDate.now());
    }


    // Read-only, and not only as documentation: the enricher loads value-history
    // ENTITIES for every row on the page, and outside a read-only transaction
    // Hibernate dirty-checks each of them at the end of the request for a write
    // that never happens.
    @Transactional(readOnly = true)
    public <T> Page<T> searchAll(SearchRequest request, Class<T> projectionType) {
        Specification<Employee> spec = EmployeeSpecifications.fromSearchRequest(request);
        Pageable pageable = PageableBuilder.from(request);
        Page<T> page = repository.searchWithProjection(spec, pageable, projectionType);
        if (projectionType.equals(EmployeeWithBonusView.class)) {
            @SuppressWarnings("unchecked")
            Page<EmployeeWithBonusView> rows = (Page<EmployeeWithBonusView>) page;
            employeeRowEnricher.enrich(rows);
        }
        return page;
    }


    public List<EmployeeDto> search(Boolean active, Long departmentId, LocalDate employedOn) {

        Specification<Employee> spec = Specification
                .where(EmployeeSpecifications.notArchived())
                .and(EmployeeSpecifications.isActive(active))
                .and(EmployeeSpecifications.inDepartment(departmentId))
                .and(EmployeeSpecifications.employedOn(employedOn));

        return repository.findAll(spec)
                .stream()
                .map(mapper::toDto)
                .toList();
    }

    @Transactional
    public EmployeeWithBonusView updateEmployee(Long id, EmployeeEditRequest request) {

        Employee employee = repository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Radnik nije pronađen."));

        if (request.getEmployeeNo() != null) {
            request.setEmployeeNo(request.getEmployeeNo().trim());
            if (!request.getEmployeeNo().equals(employee.getEmployeeNo())) {
                assertEmployeeNoFree(request.getEmployeeNo(), employee.getId());
            }
        }
        employee.updateFrom(request); // ONLY scalar fields

        // The start date goes to the period like every other path; unchanged
        // is a no-op there, so the edit modal re-sending it costs nothing.
        employmentPeriodService.applyEditedDates(id, request.getEmploymentStartDate(), null);

        updateDepartmentIfChanged(employee, request);
        updateEmployeeBonus(employee, request);

        // This form has no effective-date field, so the rate applies from the first
        // of the current month. Recorded here for the same reason as in
        // patchEmployee: until phase 7 drops employees.hourly_rate, both write paths
        // have to reach the history, or whichever one skipped it would be silently
        // overruled by the other on the next recalculation.
        recordHourlyRate(id, employee.getHourlyRate(), null);

        return employeeRowEnricher.enrich(repository.findEmployeeWithBonusById(id))
                .orElseThrow(() -> new EntityNotFoundException("Radnik nije pronađen."));

    }

    /**
     * Write a rate change where payroll actually reads it: the value history.
     *
     * <p>{@code employees.hourly_rate} is no longer what prices a payroll item.
     * {@code PayrollRunItemService.hourlyRateFor} resolves HOURLY_RATE in force on
     * the payroll month's START DATE and only falls back to the column when the
     * employee has no history at all. Writing the column alone therefore looked
     * like it worked and was then reverted by the next recalculation, for exactly
     * those employees who had a history row.
     *
     * <p>The old code also rewrote {@code payroll_run_items.hourly_rate} directly
     * for every open month. That is what the history exists to prevent: it
     * repriced months the rate was never in force for. Marking the items for
     * recalculation gets the correct outcome instead — each one re-resolves the
     * rate for ITS OWN month, so an earlier month keeps the earlier rate. It also
     * repairs items that the old behaviour had already overwritten.
     *
     * <p>Items are marked whatever the effective date, deliberately: a backdated
     * correction changes older months too, and only the recalculation itself can
     * tell which. Locked items are excluded by the query.
     */
    /**
     * The new employee's transport entitlement, as the dated value the payroll reads.
     *
     * <p>FIXED becomes {@code TRANSPORT_FIXED_MONTHLY} from the employment start
     * date — 0 is a real amount there, not an absence. AUTO becomes
     * {@code TRANSPORT_PER_DAY = TRUE} (paid per arrival) from the FIRST DAY of the
     * start month: a payroll month is priced on its first day, so a worker hired on
     * the 15th would otherwise get no transport for the arrivals of their first
     * month. That costs nothing — there are no arrivals before the hire date to pay.
     *
     * <p>The fixed amount keeps the exact start date on purpose: it is paid whole,
     * not per arrival, and whether a part-month earns the whole figure is not a
     * rule this code gets to invent.
     */
    private void recordInitialTransport(Employee employee) {
        LocalDate start = employee.getEmploymentStartDate();
        Long by = currentUserService.getCurrentUserId();
        if ("FIXED".equals(employee.getTransportAllowanceMode())) {
            employeePayrollValueService.changeValue(
                    employee.getId(), EmployeePayrollValueCodes.TRANSPORT_FIXED_MONTHLY,
                    employee.getTransportAllowanceRsd(), start, null, by);
        } else {
            employeePayrollValueService.changeFlag(
                    employee.getId(), EmployeePayrollValueCodes.TRANSPORT_PER_DAY,
                    true, start.withDayOfMonth(1), null, by);
        }
    }

    private void recordHourlyRate(Long employeeId, BigDecimal rate, LocalDate effectiveFrom) {
        if (rate == null) {
            return;
        }
        LocalDate from = effectiveFrom != null
                ? effectiveFrom
                : LocalDate.now().withDayOfMonth(1);

        boolean recorded = employeePayrollValueService.setValue(
                employeeId, EmployeePayrollValueCodes.HOURLY_RATE, rate, from,
                null, currentUserService.getCurrentUserId()).isPresent();

        if (!recorded) {
            return; // The rate in force from that date was already this one.
        }

        int marked = payrollRunItemRepository.markNeedsRecalculationByEmployeeId(employeeId);
        log.info("Employee {} hourly rate set to {} from {}; {} unlocked payroll item(s) "
                + "marked for recalculation", employeeId, rate, from, marked);
    }

    private void updateDepartmentIfChanged(Employee employee, EmployeeEditRequest request) {

        if (!employee.getDepartment().getId().equals(request.getDepartmentId())) {

            Department department = departmentRepository.findById(request.getDepartmentId())
                    .orElseThrow(() -> new EntityNotFoundException("Odeljenje nije pronađeno."));

            employee.setDepartment(department);
        }
    }


    private void updateEmployeeBonus(Employee employee, EmployeeEditRequest request) {

        if (request.getCategoryId() == null) {
            return;
        }

        BonusCategory category = bonusCategoryRepository.findById(request.getCategoryId())
                .orElseThrow(() -> new EntityNotFoundException("Kategorija bonusa nije pronađena."));

        // Example: assume only ONE active bonus per employee
        Optional<EmployeeBonus> currentBonus = employeeBonusRepository.findActiveBonus(employee.getId(), request.getCategoryId());
        System.out.println("Employee is: " + currentBonus + " and: " + employee.getId() + ", " + request.getCategoryId());
        if (currentBonus.isEmpty()) {
            // Create new bonus
            EmployeeBonus newBonus = new EmployeeBonus();
            newBonus.setEmployee(employee);
            newBonus.setBonusCategory(category);
            newBonus.setStartDate(LocalDate.now());

            employeeBonusRepository.save(newBonus);
        }
    }

    public Page<EmployeeWithBonusView> getEmployeeBonusTable(Pageable pageable) {
        return employeeRowEnricher.enrich(repository.findEmployeesWithCurrentBonus(pageable));
    }


    @Transactional
    public Employee update(Long id, Employee updated) {
        Employee e = repository.findById(id).orElseThrow();

        e.setFirstName(updated.getFirstName());
        e.setLastName(updated.getLastName());
        e.setDepartment(updated.getDepartment());
        // Employment dates are written to the CURRENT period, not here: these
        // columns are a trigger-maintained mirror of it, so setting them directly
        // would be overwritten by the next period change and disagree with the
        // periods until then.
        employmentPeriodService.applyEditedDates(
                e.getId(), updated.getEmploymentStartDate(), updated.getEmploymentEndDate());
        e.setActive(updated.isActive());
        e.setEmail(updated.getEmail());
        e.setNormGraceDays(updated.getNormGraceDays());
        e.setProbationEndDate(updated.getProbationEndDate());
        e.setTransportAllowanceRsd(updated.getTransportAllowanceRsd());
        e.setNotes(updated.getNotes());

        return repository.save(e);
    }

    @Transactional
    public void archive(Long id) {
        Employee e = repository.findById(id).orElseThrow();
        e.setArchivedAt(OffsetDateTime.now());
        e.setActive(false);
        repository.save(e);
    }

    @Transactional
    public void archiveEmployee(Long id, ArchiveEmployeeRequest req) {
        Employee employee = repository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Radnik nije pronađen (id: " + id + ")."));

        LocalDate endedOn = req.getEmploymentEndDate() != null ? req.getEmploymentEndDate() : LocalDate.now();

        if (employee.getEmploymentStartDate() != null && endedOn.isBefore(employee.getEmploymentStartDate())) {
            throw new IllegalArgumentException(
                    "Datum prestanka rada ne može biti pre početka rada ("
                            + employee.getEmploymentStartDate() + ").");
        }

        // Closes the open spell in employee_employment_periods, which is the
        // authority; employees.employment_end_date is a trigger-maintained mirror
        // of it and must not be written directly.
        employmentPeriodService.applyEditedDates(employee.getId(), null, endedOn);

        // now(), not endedOn: this records when the row was hidden, not when the
        // person stopped working. The second question is answered by the period.
        employee.setArchivedAt(OffsetDateTime.now());
        employee.setActive(false);
        repository.save(employee);

        // The decision, written beside the change (V79): the row holds only
        // the LAST archive, and a return to work clears even that. The reason
        // names the date the person stopped working, which occurred_at (when
        // the row was hidden) does not answer.
        archiveEventService.record(ArchiveEntityType.EMPLOYEE, id,
                ArchiveEvent.Action.ARCHIVE,
                "Prestanak rada " + endedOn.format(SERBIAN_DATE));
    }

    @Transactional(readOnly = true)
    public EmployeeDetailDto getEmployeeDetail(Long id) {
        Employee employee = repository.findByIdWithDetails(id)
                .orElseThrow(() -> new EntityNotFoundException("Radnik nije pronađen (id: " + id + ")."));
        Long openSchemeId = employee.getCompensationSchemePeriods() == null ? null
                : employee.getCompensationSchemePeriods().stream()
                        .filter(h -> h.getValidUntil() == null && h.getArchivedAt() == null)
                        .map(h -> h.getCompensationScheme().getId())
                        .findFirst()
                        .orElse(null);
        Boolean paysMonthlyBonus = openSchemeId == null ? null
                : monthlyBonusPolicy.paysMonthlyBonus(openSchemeId, LocalDate.now());
        return new EmployeeDetailDto(employee, employmentPeriodService.canEditEmploymentStart(id),
                paysMonthlyBonus);
    }

    /**
     * A šifra is free when no OTHER worker holds it, case ignored and archived
     * workers counted — the reading of {@code uq_employees_employee_no_ci}. Asked
     * here so the refusal names the holder instead of a constraint.
     */
    private void assertEmployeeNoFree(String employeeNo, Long ownId) {
        if (employeeNo == null || employeeNo.isEmpty()) {
            throw new IllegalArgumentException("Šifra radnika je obavezna.");
        }
        if (employeeNo.length() > 255) {
            throw new IllegalArgumentException("Šifra radnika može imati najviše 255 znakova.");
        }
        repository.findFirstByEmployeeNoIgnoreCase(employeeNo)
                .filter(holder -> !holder.getId().equals(ownId))
                .ifPresent(holder -> {
                    throw new com.aleksandarparipovic.marel_app.common.ConflictException(
                            "Šifra „" + employeeNo + "” je već dodeljena radniku " + holder.getFullName()
                                    + (holder.isArchived() ? " (arhiviran)" : "") + ".");
                });
    }

    @Transactional
    public EmployeeWithBonusView patchEmployee(Long id, EmployeePatchRequest req) {
        Employee employee = repository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Radnik nije pronađen (id: " + id + ")."));

        /*
         * Read BEFORE anything is written: what matters is the TRANSITION, and
         * once setActive has run there is nothing left to compare against.
         *
         * This is the only live path that can turn `active` back on — the PUT
         * form (EmployeeEditRequest) carries no such field, and archive() only
         * ever turns it off.
         */
        boolean wasInactive = !employee.isActive();

        // The šifra may be changed (owner, 2026-12-14). It is not a key: nothing
        // refers to a worker by it — shifts, records and payroll point at the id
        // and read the šifra through a join. What it must stay is unique among
        // ALL workers, archived included, as the index already holds.
        if (req.getEmployeeNo() != null) {
            String employeeNo = req.getEmployeeNo().trim();
            if (!employeeNo.equals(employee.getEmployeeNo())) {
                assertEmployeeNoFree(employeeNo, employee.getId());
                employee.setEmployeeNo(employeeNo);
            }
        }
        if (req.getFirstName() != null) employee.setFirstName(req.getFirstName());
        if (req.getLastName() != null) employee.setLastName(req.getLastName());
        if (req.getTransportAllowanceRsd() != null) employee.setTransportAllowanceRsd(req.getTransportAllowanceRsd());
        if (req.getTransportAllowanceMode() != null)
        {
            if(req.getTransportAllowanceMode().equals("FIXED")) {
                employee.setTransportAllowanceRsd(req.getTransportAllowanceRsd());
            }else{
                employee.setTransportAllowanceMode(null);
            }
            employee.setTransportAllowanceMode(req.getTransportAllowanceMode());
        }
        // Straight to the period; employees.* are the trigger's mirror of it.
        employmentPeriodService.applyEditedDates(
                employee.getId(), req.getEmploymentStartDate(), req.getEmploymentEndDate());
        // A scheduled end of employment is cancelled with an explicit flag:
        // in this PATCH a null employmentEndDate means "no change", so null
        // cannot carry "clear it".
        if (Boolean.TRUE.equals(req.getClearEmploymentEndDate())) {
            employmentPeriodService.clearEndDate(employee.getId());
        }
        if (req.getActive() != null) {
            employee.setActive(req.getActive());
            /*
             * The TRANSITION is the event, not the field: the form sends the
             * whole employee on every save, so active arrives here on edits
             * that have nothing to do with the archive. The DB trigger
             * clears archived_at on the way back up; this writes down that
             * somebody decided it (V79).
             */
            if (wasInactive && req.getActive()) {
                archiveEventService.record(ArchiveEntityType.EMPLOYEE, id,
                        ArchiveEvent.Action.RESTORE, null);
                /*
                 * A worker who left has ended_on on their period, and the 06:30
                 * scheduler reads it: without clearing it, the return would be
                 * silently undone the next morning. The old end date is not
                 * lost — the archive events and the audit trail both carry it.
                 */
                employmentPeriodService.clearEndDate(employee.getId());
            } else if (!wasInactive && !req.getActive()) {
                archiveEventService.record(ArchiveEntityType.EMPLOYEE, id,
                        ArchiveEvent.Action.ARCHIVE, null);
            }
        }
        // Routed to the PERIOD, not the column. employees.norm_grace_days is a
        // trigger-maintained mirror and ProbationPolicy reads the period's
        // generated probation_end_date — setting the column alone changed
        // nothing, so probation could not actually be edited at all.
        if (req.getNormGraceDays() != null) {
            employmentPeriodService.changeProbationDays(employee.getId(), req.getNormGraceDays())
                    .ifPresent(range -> employeeRowRecalculator.recalculate(
                            employee, range[0], range[1],
                            "Trajanje probnog perioda promenjeno na " + req.getNormGraceDays() + " dana"));
        }
        // null = no change, blank = cleared; a blank e-mail would also fail its CHECK.
        if (req.getNotes() != null)                employee.setNotes(blankToNull(req.getNotes()));
        if (req.getEmail() != null)                employee.setEmail(blankToNull(req.getEmail()));
        if (req.getMobilePhone() != null)          employee.setMobilePhone(blankToNull(req.getMobilePhone()));
        if (req.getBirthDate() != null) {
            // The POJO carries no bean-validation annotations, so the bound is
            // checked here; the DB CHECK only refuses pre-1900 garbage.
            if (req.getBirthDate().isAfter(LocalDate.now())) {
                throw new IllegalArgumentException("Datum rođenja ne može biti u budućnosti.");
            }
            employee.setBirthDate(req.getBirthDate());
        }
        if (req.getAddress() != null)              employee.setAddress(blankToNull(req.getAddress()));
        if (req.getCity() != null)                 employee.setCity(blankToNull(req.getCity()));
        if (req.getPreferredLocale() != null) {
            // Validated against the supported set rather than passed through: the
            // column has a CHECK constraint, and a raw constraint violation is a
            // 500 the user cannot act on.
            //
            // isSupported rather than SUPPORTED.contains: the latter is
            // case-sensitive, so "SR-LATN" was refused here while normalize()
            // accepted it everywhere else — two different notions of "supported"
            // in one application. What is stored is normalize()'s canonical
            // spelling, so the column cannot collect casing variants.
            if (!AppLocales.isSupported(req.getPreferredLocale())) {
                throw new IllegalArgumentException(
                        "Nepodržan jezik: " + req.getPreferredLocale()
                                + ". Dozvoljeni su: " + String.join(", ", AppLocales.SUPPORTED) + ".");
            }
            employee.setPreferredLocale(AppLocales.normalize(req.getPreferredLocale()));
        }

        if (req.getHourlyRate() != null) {
            employee.setHourlyRate(req.getHourlyRate());
        }

        // NOT written here any more. Since 2026-09-22-01 the column is a
        // trigger-maintained mirror of employee_work_category_periods, so setting
        // it directly would be overwritten by the next period change and disagree
        // with the history until then. Use POST /employees/{id}/work-category-history.
        if (req.getDefaultWorkCategoryId() != null) {
            throw new IllegalArgumentException(
                    "Podrazumevana kategorija rada se menja preko istorije kategorija, "
                            + "sa datumom od kada važi.");
        }

        if (req.getDepartmentId() != null) {
            Department department = departmentRepository.findById(req.getDepartmentId())
                    .orElseThrow(() -> new EntityNotFoundException("Odeljenje nije pronađeno (id: " + req.getDepartmentId() + ")."));
            employee.setDepartment(department);
        }

        if (req.getCategoryId() != null) {
            BonusCategory category = bonusCategoryRepository.findById(req.getCategoryId())
                    .orElseThrow(() -> new EntityNotFoundException("Kategorija bonusa nije pronađena (id: " + req.getCategoryId() + ")."));
            boolean alreadyActive = employeeBonusRepository.findActiveBonus(employee.getId(), req.getCategoryId()).isPresent();
            if (!alreadyActive) {
                EmployeeBonus newBonus = new EmployeeBonus();
                newBonus.setEmployee(employee);
                newBonus.setBonusCategory(category);
                newBonus.setStartDate(LocalDate.now());
                employeeBonusRepository.save(newBonus);
            }
        }

        repository.save(employee);

        recordHourlyRate(id, req.getHourlyRate(), req.getHourlyRateEffectiveFrom());

        openKartonOnReturnToWork(employee, wasInactive);

        return employeeRowEnricher.enrich(repository.findEmployeeWithBonusById(id))
                .orElseThrow(() -> new EntityNotFoundException("Radnik nije pronađen (id: " + id + ")."));
    }

    /**
     * A karton for THIS month when somebody is put back on the payroll.
     *
     * <p>Beside the one opened at creation, and for a different month on purpose:
     * a returning employee starts working NOW, not on the date they were first
     * hired, and it is this month they have to appear in. Employment start is the
     * right answer only the first time.
     *
     * <p>Only on the TRANSITION. Every save of the employee screen sends the whole
     * form, so an already-active employee is "set active" on each one — reacting
     * to the value rather than to the change would reopen a karton in whatever
     * month somebody last corrected a phone number.
     *
     * <p>No {@code PayrollMonthInitEvent}, for the same reason as at creation:
     * one person moving does not start a whole month's payroll.
     */
    private void openKartonOnReturnToWork(Employee employee, boolean wasInactive) {
        if (!wasInactive || !employee.isActive()) {
            return;
        }
        employeeRecordService.getOrCreateMonthlyRecord(employee.getId(), LocalDate.now());
    }
}
