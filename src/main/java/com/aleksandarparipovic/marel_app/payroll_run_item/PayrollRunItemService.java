package com.aleksandarparipovic.marel_app.payroll_run_item;

import com.aleksandarparipovic.marel_app.common.ConflictException;
import com.aleksandarparipovic.marel_app.common.i18n.AppLocales;
import com.aleksandarparipovic.marel_app.common.jpa.EntityReferenceProvider;
import com.aleksandarparipovic.marel_app.employee.Employee;
import com.aleksandarparipovic.marel_app.employee_payroll_value.EmployeePayrollValueCodes;
import com.aleksandarparipovic.marel_app.payroll_calculation.CalculationKeys;
import com.aleksandarparipovic.marel_app.payroll_calculation.calculators.MonthlyBonusCalculator;
import com.aleksandarparipovic.marel_app.payroll_calculation.ComponentContext;
import com.aleksandarparipovic.marel_app.payroll_calculation.ComponentResult;
import com.aleksandarparipovic.marel_app.payroll_calculation.PayrollCalculatorRegistry;
import com.aleksandarparipovic.marel_app.payroll_calculation.calculators.MealAllowanceCalculator;
import com.aleksandarparipovic.marel_app.payroll_calculation.calculators.TransportAllowanceCalculator;
import com.aleksandarparipovic.marel_app.employee_payroll_value.EmployeePayrollValueService;
import com.aleksandarparipovic.marel_app.payroll_adjustment_category.PayrollAdjustmentCategoryNameResolver;
import com.aleksandarparipovic.marel_app.payroll_adjustment_category.PayrollAdjustmentCategoryRepository;
import com.aleksandarparipovic.marel_app.work_category_resolution.EffectiveComponentConfig;
import com.aleksandarparipovic.marel_app.work_category_resolution.IncompletePayrollConfigurationException;
import com.aleksandarparipovic.marel_app.work_category_resolution.PayrollSchemeScope;
import com.aleksandarparipovic.marel_app.work_category_resolution.PayrollSchemeScopeService;
import com.aleksandarparipovic.marel_app.work_code.WorkCodeCategoryNameResolver;
import com.aleksandarparipovic.marel_app.monthly_report.MonthlyReport;
import com.aleksandarparipovic.marel_app.app_settings.AppSettingService;
import com.aleksandarparipovic.marel_app.monthly_report.MonthlyReportRepository;
import com.aleksandarparipovic.marel_app.monthly_report_category.MonthlyReportCategory;
import com.aleksandarparipovic.marel_app.monthly_report_category.MonthlyReportCategoryRepository;
import com.aleksandarparipovic.marel_app.payroll_adjustment.PayrollAdjustment;
import com.aleksandarparipovic.marel_app.payroll_adjustment.PayrollAdjustmentRepository;
import com.aleksandarparipovic.marel_app.payroll_adjustment_category.PayrollAdjustmentCategory;
import com.aleksandarparipovic.marel_app.payroll_adjustment_category.PayrollAdjustmentSection;
import com.aleksandarparipovic.marel_app.payroll_time_adjustment.PayrollTimeAdjustment;
import com.aleksandarparipovic.marel_app.payroll_time_adjustment.PayrollTimeAdjustmentCategory;
import com.aleksandarparipovic.marel_app.payroll_time_adjustment.PayrollTimeAdjustmentCategoryRepository;
import com.aleksandarparipovic.marel_app.payroll_time_adjustment.PayrollTimeAdjustmentRepository;
import com.aleksandarparipovic.marel_app.payroll_run.PayrollRun;
import com.aleksandarparipovic.marel_app.payroll_run_item.dto.AdjustmentPatchDto;
import com.aleksandarparipovic.marel_app.payroll_run_item.dto.CustomAdjustmentCreateRequest;
import com.aleksandarparipovic.marel_app.payroll_run_item.dto.PayrollAdjustmentDetailDto;
import com.aleksandarparipovic.marel_app.payroll_run_item.dto.PayrollAdjustmentSectionDto;
import com.aleksandarparipovic.marel_app.payroll_run_item.dto.PayrollRunItemCategoryDetailDto;
import com.aleksandarparipovic.marel_app.payroll_run_item.dto.PayrollRunItemCreateRequest;
import com.aleksandarparipovic.marel_app.payroll_run_item.dto.PayrollRunItemDetailResponse;
import com.aleksandarparipovic.marel_app.payroll_run_item.dto.PayrollRunItemPatchRequest;
import com.aleksandarparipovic.marel_app.payroll_run_item.dto.PayrollRunItemPermissionsDto;
import com.aleksandarparipovic.marel_app.payroll_run_item.dto.PayrollRunItemResponse;
import com.aleksandarparipovic.marel_app.payroll_run_item_category.PayrollRunItemCategory;
import com.aleksandarparipovic.marel_app.payroll_run_item_category.PayrollRunItemCategoryRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.util.HashMap;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.springframework.data.domain.PageRequest;
import com.aleksandarparipovic.marel_app.payroll_run_item.dto.RecentPayrollSummaryDto;
import com.aleksandarparipovic.marel_app.payroll_run_item.dto.PayrollRunItemHandoverDto;
import com.aleksandarparipovic.marel_app.config.security.AppPermission;
import com.aleksandarparipovic.marel_app.payroll_field_access.PayrollFieldAccessService;
import com.aleksandarparipovic.marel_app.payroll_run_item.dto.PayrollRunItemActivityDto;
import com.aleksandarparipovic.marel_app.payroll_run_item.dto.MyPayrollSummaryDto;
import com.aleksandarparipovic.marel_app.auth.CurrentUserService;

@Service
@RequiredArgsConstructor
@Slf4j
public class PayrollRunItemService {

    private static final String STATUS_LOCKED = "LOCKED";
    private static final String STATUS_DRAFT = "DRAFT";
    /** "Odobren" — the supervisor finished the month; payroll does not see it yet. */
    private static final String STATUS_APPROVED = "APPROVED";
    /** "Predat" — handed over to payroll; what the director works from. */
    private static final String STATUS_SENT = "SENT";
    private static final String DEFAULT_CURRENCY = "RSD";
    private static final int DEFAULT_CALC_VERSION = 1;


    private final PayrollRunItemRepository payrollRunItemRepository;
    private final PayrollRunItemCategoryRepository payrollRunItemCategoryRepository;
    private final PayrollAdjustmentRepository payrollAdjustmentRepository;
    private final MonthlyReportRepository monthlyReportRepository;
    private final MonthlyReportCategoryRepository monthlyReportCategoryRepository;
    private final AppSettingService appSettingService;
    private final EntityReferenceProvider referenceProvider;
    private final CurrentUserService currentUserService;
    private final com.aleksandarparipovic.marel_app.payroll_run.PayrollVisibilityPolicy payrollVisibilityPolicy;
    private final com.aleksandarparipovic.marel_app.payroll_field_access.PayrollFieldAccessService fieldAccessService;
    private final PayrollRunItemHandoverRepository handoverRepository;
    private final FrozenPayrollView frozenPayrollView;
    private final com.aleksandarparipovic.marel_app.config.security.PermissionService permissionService;
    private final com.aleksandarparipovic.marel_app.payroll_run.PayrollRunRepository payrollRunRepository;
    private final com.aleksandarparipovic.marel_app.outbox.OutboxEventPublisher outboxEventPublisher;
    private final com.aleksandarparipovic.marel_app.employee.repository.EmployeeRepository employeeRepository;

    private static final PayrollFieldAccessService.Access DENIED_ACCESS =
            new PayrollFieldAccessService.Access(false, false);

    /**
     * Turns the detail response into storable JSON.
     *
     * <p>Its own instance rather than the context's: this runs inside a write
     * that must not depend on which Jackson configuration a given context has,
     * and the shape stored has to stay stable for as long as the records live.
     * Dates as ISO strings, so a snapshot read years from now does not depend on
     * a serialisation setting that has since changed.
     */
    private static final com.fasterxml.jackson.databind.ObjectMapper SNAPSHOT_MAPPER =
            com.fasterxml.jackson.databind.json.JsonMapper.builder()
                    .addModule(new com.fasterxml.jackson.datatype.jsr310.JavaTimeModule())
                    .disable(com.fasterxml.jackson.databind.SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
                    .build();
    private final com.aleksandarparipovic.marel_app.user.UserRepository userRepository;
    private final com.aleksandarparipovic.marel_app.performance_mark.PerformanceMarkRepository performanceMarkRepository;
    private final com.aleksandarparipovic.marel_app.employee_payroll_run_item_update.EmployeePayrollRunItemUpdateService payrollRunItemUpdateService;
    private final WorkCodeCategoryNameResolver workCodeCategoryNameResolver;
    private final PayrollAdjustmentCategoryNameResolver payrollAdjustmentCategoryNameResolver;
    private final PayrollAdjustmentCategoryRepository payrollAdjustmentCategoryRepository;
    private final PayrollTimeAdjustmentRepository timeAdjustmentRepository;
    private final PayrollTimeAdjustmentCategoryRepository timeAdjustmentCategoryRepository;
    private final PayrollSchemeScopeService payrollSchemeScopeService;
    private final EmployeePayrollValueService employeePayrollValueService;
    private final PayrollCalculatorRegistry calculatorRegistry;
    private final com.aleksandarparipovic.marel_app.work_code.repository.WorkCodeCategoryRepository workCodeCategoryRepository;
    private final com.aleksandarparipovic.marel_app.payroll_run.PayrollRunInitializationService payrollRunInitializationService;

    @jakarta.persistence.PersistenceContext
    private jakarta.persistence.EntityManager entityManager;

    // ─── Standard CRUD ──────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<PayrollRunItem> findAll() {
        return withCorrections(payrollRunItemRepository.findAll());
    }

    @Transactional(readOnly = true)
    public PayrollRunItem findById(Long id) {
        return withCorrection(payrollRunItemRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Stavka obračuna nije pronađena.")));
    }

    /**
     * Fill the derived minute correction on an item about to leave the service.
     *
     * <p>manual_adjusted_minutes was a column written from payroll_time_adjustments
     * on every save. The rows are the record — one per cause, each with its reason
     * and its own audit trail — and the column was a second copy that only stayed
     * right because every writer remembered to keep it right. This reads it where
     * it lives, at the moment it is needed.
     */
    private PayrollRunItem withCorrection(PayrollRunItem item) {
        if (item != null) {
            item.setManualAdjustedMinutes(payableMinuteCorrectionFor(item.getId()));
        }
        return item;
    }

    /**
     * The same for a whole list, in ONE query.
     *
     * <p>Per-item would be a query per row of a payroll run — the shape
     * PayrollSchemeScopeBatchingIT exists to keep out of this class.
     */
    private List<PayrollRunItem> withCorrections(List<PayrollRunItem> items) {
        if (items.isEmpty()) {
            return items;
        }
        Map<Long, Integer> byItem = new HashMap<>();
        timeAdjustmentRepository.sumPayableMinutesByItem(
                        items.stream().map(PayrollRunItem::getId).filter(Objects::nonNull).toList())
                .forEach(row -> byItem.put((Long) row[0], ((Number) row[1]).intValue()));

        // Absent means no correction: GROUP BY returns no row for an item with
        // none, and 0 is what "nothing was corrected" reads as on screen.
        items.forEach(item -> item.setManualAdjustedMinutes(byItem.getOrDefault(item.getId(), 0)));
        return items;
    }

    @Transactional(readOnly = true)
    public List<RecentPayrollSummaryDto> getRecentByEmployee(Long employeeId, int size) {
        return payrollRunItemRepository.findRecentByEmployeeId(employeeId, PageRequest.of(0, size))
                .stream()
                .map(RecentPayrollSummaryDto::new)
                // Same rule as the payroll list: the employee page shows the
                // very same figure, so hiding it in one place only would be a
                // curtain rather than a permission.
                .map(dto -> payrollVisibilityPolicy.canSeeAmounts()
                        ? dto
                        : new RecentPayrollSummaryDto(
                                dto.id(), dto.monthlyReportId(), dto.period(),
                                payrollVisibilityPolicy.visibleStatus(dto.status()), null, null))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<PayrollRunItemActivityDto> getLastActivityByMonth(int year, int month) {
        Long userId = currentUserService.getCurrentUserId();
        return payrollRunItemRepository.findItemLastActivityByUserAndMonth(userId, year, month);
    }

    @Transactional
    public PayrollRunItem create(PayrollRunItemCreateRequest request) {
        PayrollRunItem entity = new PayrollRunItem();
        entity.setId(null);
        entity.setPayrollRun(referenceProvider.getRequiredReference(PayrollRun.class, request.getPayrollRunId(), "payrollRunId"));
        entity.setEmployee(referenceProvider.getRequiredReference(Employee.class, request.getEmployeeId(), "employeeId"));
        if (request.getMonthlyReportId() != null) {
            MonthlyReport mr = monthlyReportRepository.findById(request.getMonthlyReportId())
                    .orElseThrow(() -> new IllegalArgumentException("Mesečni izveštaj nije pronađen (id: " + request.getMonthlyReportId() + ")."));
            entity.setMonthlyReport(mr);
            entity.setPeriod(mr.getStartDate());
        }
        initializeCreateDefaults(entity);
        return payrollRunItemRepository.save(entity);
    }

    @Transactional
    public PayrollRunItem update(Long id, PayrollRunItem entity) {
        if (!payrollRunItemRepository.existsById(id)) {
            throw new IllegalArgumentException("Stavka obračuna nije pronađena.");
        }
        entity.setId(id);
        return payrollRunItemRepository.save(entity);
    }

    @Transactional
    public void delete(Long id) {
        if (!payrollRunItemRepository.existsById(id)) {
            throw new IllegalArgumentException("Stavka obračuna nije pronađena.");
        }
        payrollRunItemRepository.deleteById(id);
    }

    // ─── Version-based access (lazy recalculation on demand) ────────────────

    /**
     * Returns the payroll run item, automatically recalculating it if the linked
     * {@code monthly_reports.version} has advanced past {@code based_on_version}.
     *
     * <p>Rules:
     * <ul>
     *   <li>Status {@code LOCKED} → always return as-is, never recalculate.</li>
     *   <li>No linked monthly report → return as-is.</li>
     *   <li>{@code monthly_reports.version == based_on_version} → up to date, return as-is.</li>
     *   <li>Version mismatch → recalculate, persist, return fresh item.</li>
     * </ul>
     */
    /** Mark every unlocked, unarchived item stale. Its own transaction, on purpose. */
    @Transactional
    public int flagAllForRecalculation() {
        return payrollRunItemRepository.flagAllForRecalculation();
    }

    @Transactional(readOnly = true)
    public List<Long> recalculableItemIds() {
        return payrollRunItemRepository.findAllRecalculableIds();
    }

    @Transactional
    public PayrollRunItem getForPayrollAccess(Long id) {
        // Wrapped rather than filled at each of the four exits below — one of them
        // is easy to add and forget, and then one screen shows the correction and
        // another shows nothing.
        return withCorrection(loadForPayrollAccess(id));
    }

    private PayrollRunItem loadForPayrollAccess(Long id) {
        PayrollRunItem item = payrollRunItemRepository.findByIdWithMonthlyReport(id)
                .orElseThrow(() -> new IllegalArgumentException("Stavka obračuna nije pronađena (id: " + id + ")."));

        // LOCKED items are immutable snapshots — ignore any version mismatch
        if (STATUS_LOCKED.equals(item.getStatus())) {
            log.debug("PayrollRunItem {} is LOCKED – skipping version check", id);
            return item;
        }

        MonthlyReport mr = item.getMonthlyReport();
        if (mr == null) {
            log.debug("PayrollRunItem {} has no linked MonthlyReport – skipping version check", id);
            return item;
        }

        // Same reasoning as in refreshIfStale, which keeps its own copy of this
        // check: the monthly report's version guards the AMOUNTS, not the ROW
        // SET. The row set also follows the employee's compensation scheme, and
        // changing that does not touch the monthly report — so an item refreshed
        // before a scheme change would look up to date forever and never grow the
        // row its work now lands on.
        // Resolved ONCE here and handed to both steps. Both need it, and both used
        // to resolve it for themselves — four queries where two do, multiplied by
        // every row of a payroll run.
        PayrollSchemeScope scope = scopeFor(item);

        boolean addedRowWithActivity = reconcileItemCategories(item, mr, scope);

        Integer latestVersion = mr.getVersion();
        Integer usedVersion   = item.getBasedOnVersion();
        boolean versionStale  = latestVersion != null && !latestVersion.equals(usedVersion);
        boolean flaggedForRecalc = Boolean.TRUE.equals(item.getNeedsRecalculation());

        if (!versionStale && !flaggedForRecalc && !addedRowWithActivity) {
            log.debug("PayrollRunItem {} is up-to-date at version {}", id, latestVersion);
            return item;
        }

        if (flaggedForRecalc) {
            log.info("PayrollRunItem {} is flagged for recalculation (needs_recalculation=true) – recalculating", id);
        } else {
            log.info("PayrollRunItem {} is stale (based_on_version={}, monthly_report.version={}) – recalculating",
                    id, usedVersion, latestVersion);
        }
        return recalculateFromMonthlyReport(item, mr, scope);
    }

    /**
     * Convenience lookup by payroll run + employee with the same version-check semantics.
     * Creates a new item skeleton if none exists yet for this run/employee combination.
     */
    @Transactional
    public List<PayrollRunItem> getForPayrollRun(Long payrollRunId) {
        // Archived items are out of every list (a worker whose obračun is no
        // longer kept, among others).
        List<PayrollRunItem> items = payrollRunItemRepository.findByPayrollRun_Id(payrollRunId).stream()
                .filter(i -> i.getArchivedAt() == null)
                .toList();
        if (items.isEmpty()) {
            return items;
        }
        ScopeSource scopes = scopeSourceFor(items);
        return withCorrections(items.stream()
                .map(item -> STATUS_LOCKED.equals(item.getStatus()) ? item : refreshIfStale(item, scopes))
                .toList());
    }

    /**
     * Where a scope comes from for one item.
     *
     * <p>Two implementations, one meaning. A payroll run resolves the whole batch
     * up front; anything else resolves per item. Kept as an interface rather than
     * a nullable map so that "no batch was possible" degrades to the old
     * per-item resolution instead of to the very different "unrestricted".
     */
    private interface ScopeSource {
        PayrollSchemeScope scopeOf(PayrollRunItem item);
    }

    /**
     * One scheme resolution for a whole payroll run.
     *
     * <p>Every item in a run belongs to the same month, and a factory has a
     * handful of schemes against hundreds of employees, so this is a fixed number
     * of queries instead of four per row. Same reasoning as
     * {@link PayrollSchemeScopeService#scopesFor}, which is built for it.
     */
    private ScopeSource scopeSourceFor(List<PayrollRunItem> items) {
        LocalDate anyPeriod = items.stream()
                .map(PayrollRunItem::getPeriod)
                .filter(java.util.Objects::nonNull)
                .findFirst()
                .orElse(null);

        if (anyPeriod == null) {
            // Nothing to batch on. Fall back to exactly what happened before.
            return this::scopeFor;
        }

        LocalDate start = anyPeriod.withDayOfMonth(1);
        LocalDate end = start.withDayOfMonth(start.lengthOfMonth());

        List<Long> employeeIds = items.stream()
                .map(PayrollRunItem::getEmployee)
                .filter(java.util.Objects::nonNull)
                .map(Employee::getId)
                .distinct()
                .toList();

        Map<Long, PayrollSchemeScope> byEmployee = payrollSchemeScopeService.scopesFor(
                employeeIds, start, end,
                // Only the category VERSIONS governing this month: a
                // re-versioned code keeps its closed rows, and the superseded
                // version of a code is not one of the month's categories.
                workCodeCategoryRepository.findByIsActiveTrueAndArchivedAtIsNullOrderByDisplayOrderAscIdAsc()
                        .stream().filter(c -> c.isInForceDuring(start, end)).toList(),
                payrollAdjustmentCategoryRepository.findByIsActiveTrueAndArchivedAtIsNull());

        // Absent from the map means no scheme period covers the month, which
        // callers read as unrestricted — the same answer scopeFor gives.
        return item -> item.getEmployee() == null ? null : byEmployee.get(item.getEmployee().getId());
    }

    // ─── Locking ────────────────────────────────────────────────────────────

    /**
     * Freeze one payroll item so nothing recalculates it again.
     *
     * <p>Until now nothing in the codebase ever did this. {@code getForPayrollAccess}
     * honoured a LOCKED status and the permissions DTO reported {@code canLock},
     * but no code path set it — so every payroll month back to 2023 stayed exposed
     * to the next change in the calculation, and D8's "a required manual line
     * blocks locking" had nothing to block.
     *
     * <p>Locking is what makes a calculated month a RECORD rather than a view: from
     * here on the amounts are what was paid, whatever the rules become later.
     *
     * @throws ConflictException when a required manual line has no input, listing
     *         each one. A month cannot be frozen while somebody still owes it a
     *         number — the alternative is freezing a zero that was never a decision.
     */
    @Transactional
    public PayrollRunItem lock(Long id) {
        markHumanDecision(id);
        PayrollRunItem item = payrollRunItemRepository.findByIdWithMonthlyReport(id)
                .orElseThrow(() -> new IllegalArgumentException("Stavka obračuna nije pronađena (id: " + id + ")."));

        if (STATUS_LOCKED.equals(item.getStatus())) {
            return item;
        }

        // The chain is DRAFT -> APPROVED -> SENT -> LOCKED. Payroll freezes what
        // the shop floor handed over; freezing anything earlier would make
        // permanent a month nobody has said is finished — or one payroll was
        // never given.
        if (!STATUS_SENT.equals(item.getStatus())) {
            throw new ConflictException(
                    "Obračun se zaključava tek kada bude predat. Trenutno stanje: "
                            + item.getStatus() + ".");
        }

        // Recalculate first. Locking a stale item would freeze figures that were
        // already out of date at the moment they became permanent.
        item = getForPayrollAccess(id);

        List<String> pending = pendingRequiredInputs(item);
        if (!pending.isEmpty()) {
            throw new ConflictException(
                    "Obračun se ne može zaključati dok se ne unesu obavezne stavke: "
                            + String.join(", ", pending) + ".");
        }

        item.setStatus(STATUS_LOCKED);
        item.setLockedAt(OffsetDateTime.now());
        item.setLockedBy(currentUserService.getCurrentUserId());
        item.setUpdatedAt(OffsetDateTime.now());

        PayrollRunItem locked = payrollRunItemRepository.save(item);

        // AFTER the save, so the figures the step records are the ones that were
        // frozen — the recalculation above may have moved them.
        recordHandover(locked, PayrollRunItemHandover.EVENT_LOCKED,
                STATUS_SENT, STATUS_LOCKED, null);

        log.info("PayrollRunItem {} locked by user {}", id, locked.getLockedBy());
        return locked;
    }

    /**
     * Required manual lines nobody has filled in yet.
     *
     * <p>"Not entered" and "entered as 0" are different, and only
     * {@code has_manual_input} can tell them apart — an amount of zero is a
     * perfectly good answer once somebody has actually given it. Without the flag a
     * required line would either block forever or never block at all.
     */
    @Transactional(readOnly = true)
    public List<String> pendingRequiredInputs(PayrollRunItem item) {
        PayrollSchemeScope scope = scopeFor(item);

        return payrollAdjustmentRepository.findByPayrollRunItemIdWithCategory(item.getId()).stream()
                .filter(a -> {
                    EffectiveComponentConfig config =
                            scope.componentConfig(a.getPayrollAdjustmentCategory().getId());
                    return config != null && config.allowed() && config.requiredManualInput();
                })
                .filter(a -> !Boolean.TRUE.equals(a.getHasManualInput()))
                .map(a -> a.getPayrollAdjustmentCategory().getCode())
                .sorted()
                .toList();
    }

    /**
     * The supervisor finishes the month: DRAFT → APPROVED, "odobren".
     *
     * <p>Not yet the handover — payroll does not see an APPROVED month. The
     * handover is {@link #sendOne} / {@link #sendMonth}, taken
     * once every payroll of the month is approved.
     *
     * <p>Recalculates and checks required inputs FIRST, for the same reason
     * {@link #lock} does: the figures recorded as "what was approved" have to
     * be the ones that were actually true, not ones that went stale before
     * anybody looked.
     *
     * <p>Idempotent — approving an already-approved month is not an error
     * and does not add a second row, otherwise a double-clicked button would
     * invent an approval that never happened.
     */
    @Transactional
    public PayrollRunItem submit(Long id, String note) {
        markHumanDecision(id);
        PayrollRunItem item = payrollRunItemRepository.findByIdWithMonthlyReport(id)
                .orElseThrow(() -> new IllegalArgumentException("Stavka obračuna nije pronađena (id: " + id + ")."));

        if (STATUS_APPROVED.equals(item.getStatus())) {
            return item;
        }
        if (STATUS_SENT.equals(item.getStatus())) {
            throw new ConflictException("Obračun je već predat obračunskoj službi.");
        }
        if (STATUS_LOCKED.equals(item.getStatus())) {
            throw new ConflictException("Zaključan obračun se ne može ponovo odobriti.");
        }

        item = getForPayrollAccess(id);

        List<String> pending = pendingRequiredInputs(item);
        if (!pending.isEmpty()) {
            throw new ConflictException(
                    "Obračun se ne može odobriti dok se ne unesu obavezne stavke: "
                            + String.join(", ", pending) + ".");
        }

        String before = item.getStatus();
        item.setStatus(STATUS_APPROVED);
        item.setApprovedAt(OffsetDateTime.now());
        item.setUpdatedAt(OffsetDateTime.now());
        PayrollRunItem saved = payrollRunItemRepository.save(item);

        recordHandover(saved, PayrollRunItemHandover.EVENT_APPROVED, before, STATUS_APPROVED, note);
        log.info("PayrollRunItem {} approved by user {}", id, currentUserService.getCurrentUserId());
        return saved;
    }

    /**
     * Hand ONE payroll over to payroll: APPROVED → SENT.
     *
     * <p>The exception to the month-at-once rule, so it carries a mandatory
     * reason — the director reading one payroll arriving alone is owed the why.
     */
    @Transactional
    public PayrollRunItem sendOne(Long id, String note) {
        if (note == null || note.isBlank()) {
            throw new ConflictException(
                    "Za predaju pojedinačnog obračuna obavezan je komentar — zašto se predaje sam.");
        }
        markHumanDecision(id);
        PayrollRunItem item = payrollRunItemRepository.findByIdWithMonthlyReport(id)
                .orElseThrow(() -> new IllegalArgumentException("Stavka obračuna nije pronađena (id: " + id + ")."));

        if (STATUS_SENT.equals(item.getStatus())) {
            return item;
        }
        if (!STATUS_APPROVED.equals(item.getStatus())) {
            throw new ConflictException(
                    "Predaje se samo odobren obračun. Trenutno stanje: " + item.getStatus() + ".");
        }

        PayrollRunItem sent = markSent(item, note);
        publishSentEvent(com.aleksandarparipovic.marel_app.outbox.OutboxEventType.PAYROLL_ITEM_SENT, sent, 1, note);
        log.info("PayrollRunItem {} sent to payroll by user {}", id, currentUserService.getCurrentUserId());
        return sent;
    }

    /**
     * Hand the WHOLE month over: every APPROVED payroll of the month → SENT.
     *
     * <p>Refused while anything is still a draft, and refused while an employee
     * who was employed during the month has no payroll at all — a month handed
     * over with somebody missing would read as complete to the one person who
     * cannot see what is missing. The fix for the latter is "Kreiraj kartone",
     * which re-initialises the month idempotently.
     *
     * <p>Payrolls already SENT (sent one by one earlier) are skipped, so the
     * button stays pressable on a partially sent month. No password asked.
     */
    @Transactional
    public int sendMonth(int year, int month) {
        PayrollRun run = payrollRunRepository.findFirstByReportYearAndReportMonth(year, month)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Obračun za " + month + "/" + year + " nije pronađen."));

        List<PayrollRunItem> items = payrollRunItemRepository.findByPayrollRun_Id(run.getId()).stream()
                .filter(i -> i.getArchivedAt() == null)
                .toList();

        long drafts = items.stream().filter(i -> STATUS_DRAFT.equals(i.getStatus())).count();
        if (drafts > 0) {
            throw new ConflictException(
                    "Mesec se predaje tek kada su svi obračuni odobreni — u izradi je još: " + drafts + ".");
        }

        List<String> missing = findEmployedWithoutPayroll(year, month);
        if (!missing.isEmpty()) {
            throw new ConflictException(
                    "Mesec se ne može predati: bez obračuna su "
                            + summarizeNames(missing)
                            + ". Pokrenite „Kreiraj kartone“ da se mesec dopuni.");
        }

        List<PayrollRunItem> toSend = items.stream()
                .filter(i -> STATUS_APPROVED.equals(i.getStatus()))
                .toList();
        if (toSend.isEmpty()) {
            throw new ConflictException("Nema odobrenih obračuna za predaju.");
        }

        PayrollRunItem sample = null;
        for (PayrollRunItem item : toSend) {
            markHumanDecision(item.getId());
            sample = markSent(item, null);
        }

        publishSentEvent(com.aleksandarparipovic.marel_app.outbox.OutboxEventType.PAYROLL_MONTH_SENT,
                sample, toSend.size(), null);
        log.info("Payroll month {}/{} sent to payroll by user {} ({} items)",
                year, month, currentUserService.getCurrentUserId(), toSend.size());
        return toSend.size();
    }

    /** Workers employed during the month with no obračun for it — what blocks a send. */
    @Transactional(readOnly = true)
    public List<String> findEmployedWithoutPayroll(int year, int month) {
        YearMonth ym = YearMonth.of(year, month);
        return employeeRepository.findEmployedWithoutPayrollForMonth(
                year, month, ym.atDay(1), ym.atEndOfMonth());
    }

    /** The one place a payroll becomes SENT, so the stamp and the record never drift. */
    private PayrollRunItem markSent(PayrollRunItem item, String note) {
        item.setStatus(STATUS_SENT);
        item.setSentAt(OffsetDateTime.now());
        item.setSentBy(currentUserService.getCurrentUserId());
        item.setUpdatedAt(OffsetDateTime.now());
        PayrollRunItem saved = payrollRunItemRepository.save(item);
        recordHandover(saved, PayrollRunItemHandover.EVENT_SENT, STATUS_APPROVED, STATUS_SENT, note);
        return saved;
    }

    /** Tells payroll — in-app and by email — that payroll(s) arrived. */
    private void publishSentEvent(com.aleksandarparipovic.marel_app.outbox.OutboxEventType type,
                                  PayrollRunItem item, int count, String note) {
        PayrollRun run = item.getPayrollRun();
        Map<String, Object> payload = new HashMap<>();
        payload.put("year", run.getReportYear());
        payload.put("month", run.getReportMonth());
        payload.put("period", run.getReportYear() + "-" + String.format("%02d", run.getReportMonth()));
        payload.put("count", count);
        payload.put("actorUserId", currentUserService.getCurrentUserId());
        if (type == com.aleksandarparipovic.marel_app.outbox.OutboxEventType.PAYROLL_ITEM_SENT) {
            payload.put("payrollRunItemId", item.getId());
            payload.put("monthlyReportId",
                    item.getMonthlyReport() != null ? item.getMonthlyReport().getId() : null);
            payload.put("employeeId", item.getEmployee() != null ? item.getEmployee().getId() : null);
            payload.put("employeeName", item.getEmployee() != null ? item.getEmployee().getFullName() : null);
            if (note != null) payload.put("note", note);
        }
        outboxEventPublisher.publish(type,
                com.aleksandarparipovic.marel_app.outbox.OutboxAggregateType.PAYROLL_RUN_ITEM,
                item.getId(), payload);
    }

    /** "Petar Petrović, Ana Anić i još 3" — a refusal that names names stays readable. */
    private static String summarizeNames(List<String> names) {
        int shown = Math.min(names.size(), 5);
        String head = String.join(", ", names.subList(0, shown));
        return names.size() > shown ? head + " i još " + (names.size() - shown) : head;
    }

    /**
     * Send it back for correction: APPROVED or SENT → DRAFT.
     *
     * <p>Two different acts behind one door, told apart by who may take them:
     * an APPROVED month has not left the shop floor, so the supervisor
     * (PAYROLL_HANDOVER) pulls back their own approval; a SENT month is with
     * payroll, so only payroll (PAYROLL_LOCK) hands it back — the supervisor's
     * way is a change request.
     *
     * <p>A row of its own, so the sequence "approved, returned, approved again"
     * survives. It does NOT erase the earlier steps — that record is what a
     * later argument is settled with.
     */
    @Transactional
    public PayrollRunItem returnToDraft(Long id, String note) {
        markHumanDecision(id);
        PayrollRunItem item = payrollRunItemRepository.findByIdWithMonthlyReport(id)
                .orElseThrow(() -> new IllegalArgumentException("Stavka obračuna nije pronađena (id: " + id + ")."));

        String before = item.getStatus();
        if (STATUS_DRAFT.equals(before)) {
            return item;
        }
        if (!STATUS_APPROVED.equals(before) && !STATUS_SENT.equals(before)) {
            throw new ConflictException(
                    "Na doradu se vraća samo odobren ili predat obračun. Trenutno stanje: "
                            + before + ".");
        }
        // Only for a real signed-in caller: internal callers and tests reach
        // this with no SecurityContext, and HTTP entry is already gated by
        // @PreAuthorize — the question here is WHICH of the two permissions the
        // person needs at this step.
        if (payrollVisibilityPolicy.hasAuthenticatedUser()) {
            if (STATUS_APPROVED.equals(before)
                    && !permissionService.hasPermission(AppPermission.PAYROLL_HANDOVER)) {
                throw new ConflictException("Odobren obračun na doradu vraća onaj ko ga odobrava.");
            }
            if (STATUS_SENT.equals(before)
                    && !permissionService.hasPermission(AppPermission.PAYROLL_LOCK)) {
                throw new ConflictException(
                        "Predat obračun vraća obračunska služba. Podnesite zahtev za izmenu.");
            }
        }

        item.setStatus(STATUS_DRAFT);
        clearHandoverStamps(item);
        item.setNeedsRecalculation(true);
        item.setUpdatedAt(OffsetDateTime.now());
        PayrollRunItem saved = payrollRunItemRepository.save(item);

        recordHandover(saved, PayrollRunItemHandover.EVENT_RETURNED, before, STATUS_DRAFT, note);
        log.info("PayrollRunItem {} returned to draft from {} by user {}",
                id, before, currentUserService.getCurrentUserId());
        return saved;
    }

    /**
     * A DRAFT remembers neither being approved nor being sent — stale stamps
     * would read as a finished month to anything that checks them over status.
     */
    private static void clearHandoverStamps(PayrollRunItem item) {
        item.setApprovedAt(null);
        item.setSentAt(null);
        item.setSentBy(null);
    }

    /**
     * Grants a change request: the month goes back to the supervisor.
     *
     * <p><b>From LOCKED in ONE step</b>, not by unlocking and then returning.
     * Those are two acts for one intention, and the state between them —
     * "submitted again, briefly" — is a moment nobody decided on and that the
     * history would have to explain.
     *
     * <p>The step recorded is CHANGE_ACCEPTED rather than RETURNED, because it
     * is a different thing: RETURNED is payroll handing the month back of its
     * own accord, this is payroll agreeing to. Reading the two apart afterwards
     * is the whole reason the request exists.
     */
    @Transactional
    public PayrollRunItem reopenForChangeRequest(Long id, String note) {
        markHumanDecision(id);
        PayrollRunItem item = payrollRunItemRepository.findByIdWithMonthlyReport(id)
                .orElseThrow(() -> new IllegalArgumentException("Stavka obračuna nije pronađena (id: " + id + ")."));

        String before = item.getStatus();
        if (STATUS_DRAFT.equals(before)) {
            // Already open. The request is still answered — somebody decided —
            // but there is no status to move.
            recordHandover(item, PayrollRunItemHandover.EVENT_CHANGE_ACCEPTED,
                    before, STATUS_DRAFT, note);
            return item;
        }

        item.setStatus(STATUS_DRAFT);
        // Cleared whether or not it was set: a DRAFT that still remembered being
        // locked would read as frozen to anything that checks locked_at rather
        // than status.
        item.setLockedAt(null);
        item.setLockedBy(null);
        clearHandoverStamps(item);
        item.setNeedsRecalculation(true);
        item.setUpdatedAt(OffsetDateTime.now());
        PayrollRunItem saved = payrollRunItemRepository.save(item);

        recordHandover(saved, PayrollRunItemHandover.EVENT_CHANGE_ACCEPTED,
                before, STATUS_DRAFT, note);
        log.info("PayrollRunItem {} reopened from {} for a change request by user {}",
                id, before, currentUserService.getCurrentUserId());
        return saved;
    }

    /**
     * Records a step that does not move the payroll — the request being raised,
     * and a refusal.
     *
     * <p>Both belong on the timeline beside the submission they are about: that
     * is where somebody looks to find out why a finished month is open again, or
     * why it is not.
     */
    @Transactional
    public void recordChangeRequestStep(Long id, String event, String note) {
        PayrollRunItem item = payrollRunItemRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Stavka obračuna nije pronađena (id: " + id + ")."));
        recordHandover(item, event, item.getStatus(), item.getStatus(), note);
    }

    /**
     * Every handover step, newest first.
     *
     * <p>The same visibility rule as the live payroll applies here: a stored
     * record of an amount is still the amount, so a reader who may not see what
     * a month is worth does not get it back through its history.
     */
    @Transactional(readOnly = true)
    public List<PayrollRunItemHandoverDto> getHandovers(Long payrollRunItemId) {
        boolean amounts = payrollVisibilityPolicy.canSeeAmounts();

        /*
         * WHOSE HISTORY IS THIS.
         *
         * Payroll sees the whole chain. Everybody else sees their own half of it
         * — the handover and the requests they raised — and not what payroll
         * does with the month afterwards. Freezing it and reopening it are
         * payroll's working record; a supervisor reading "završen / otključan /
         * završen" is reading somebody else's notes about a decision that was
         * never theirs.
         *
         * Filtered on the SERVER. Hiding rows in the browser would leave them in
         * the response for anybody who looked.
         */
        boolean wholeChain = permissionService.hasPermission(AppPermission.PAYROLL_LOCK);

        List<PayrollRunItemHandoverDto> steps = new java.util.ArrayList<>(
                handoverRepository.findByPayrollRunItemIdOrderByOccurredAtDesc(payrollRunItemId).stream()
                .filter(h -> wholeChain
                        || PayrollRunItemHandover.EVENTS_VISIBLE_TO_SUBMITTER.contains(h.getEvent()))
                .map(h -> new PayrollRunItemHandoverDto(
                        h.getId(),
                        h.getEvent(),
                        h.getActorId(),
                        actorName(h.getActorId()),
                        h.getOccurredAt(),
                        h.getStatusBefore(),
                        h.getStatusAfter(),
                        amounts ? h.getTotalNetEarnings() : null,
                        amounts ? h.getNetPayableAmount() : null,
                        lineCount(h),
                        h.getPayload().get("detail") != null,
                        h.getNote()))
                .toList());

        // The month has to start somewhere, and a history that begins at the
        // first handover reads as though the payroll appeared already prepared.
        creationStep(payrollRunItemId).ifPresent(steps::add);
        return steps;
    }

    /**
     * When the payroll came into being, as the oldest entry in its history.
     *
     * <p>READ, NOT WRITTEN. Creating a payroll is not a handover — nobody decided
     * anything — and the item already records when it happened, so a row would be
     * a second copy of a fact that is already stored. Deriving it also means every
     * payroll already in the database has the entry today, without a backfill of
     * a table that cannot be corrected afterwards.
     *
     * <p>The actor is whoever opened the RUN. The item carries no author of its
     * own: items are created in bulk when a month is opened, so the person who
     * opened it is the honest answer.
     */
    private Optional<PayrollRunItemHandoverDto> creationStep(Long payrollRunItemId) {
        return payrollRunItemRepository.findById(payrollRunItemId)
                .filter(item -> item.getCreatedAt() != null)
                .map(item -> {
                    Long actorId = item.getPayrollRun() != null && item.getPayrollRun().getCreatedBy() != null
                            ? item.getPayrollRun().getCreatedBy().getId()
                            : null;
                    return new PayrollRunItemHandoverDto(
                            // No row, so no id — and nothing to open: there is no
                            // snapshot of a payroll at the instant it was empty.
                            null,
                            PayrollRunItemHandover.EVENT_CREATED,
                            actorId,
                            actorName(actorId),
                            item.getCreatedAt(),
                            null,
                            STATUS_DRAFT,
                            null,
                            null,
                            0,
                            false,
                            null);
                });
    }

    /**
     * Every adjustment line as it stands right now.
     *
     * <p>Copied, not referenced: the lines keep being recalculated afterwards,
     * and the whole purpose of the record is to answer "which line moved after
     * I handed it over".
     */
    private Map<String, Object> handoverPayload(PayrollRunItem item) {
        List<Map<String, Object>> lines =
                payrollAdjustmentRepository.findByPayrollRunItemIdWithCategory(item.getId()).stream()
                        .map(a -> {
                            Map<String, Object> line = new LinkedHashMap<>();
                            line.put("c", a.getPayrollAdjustmentCategory().getCode());
                            line.put("a", a.getAmount());
                            line.put("q", a.getQuantity());
                            line.put("u", a.getUnitAmount());
                            return line;
                        })
                        .toList();

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("v", 2);
        payload.put("lines", lines);

        /*
         * THE WHOLE RESPONSE, not just the amounts.
         *
         * The rule is that a supervisor sees the payroll AS THEY HANDED IT OVER,
         * and that cannot be assembled by pouring stored amounts back into the
         * live structure: a line added after the handover, or a category
         * renamed, would produce a screen showing something that was never
         * submitted — precisely what the record exists to prevent.
         *
         * STORED AT TRUE VALUES, which is why it is built with field access off.
         * A supervisor who cannot see every line still hands over the whole
         * payroll; recording only their half would make the record useless to
         * payroll and would quietly shrink what they are later shown to have
         * submitted. Who may read it back is decided on read, as everywhere else.
         */
        try {
            Long monthlyReportId = item.getMonthlyReport() != null ? item.getMonthlyReport().getId() : null;
            if (monthlyReportId != null) {
                payload.put("detail", SNAPSHOT_MAPPER.convertValue(
                        getDetails(monthlyReportId, null, false),
                        new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() {}));
            }
        } catch (RuntimeException ex) {
            // A handover must not fail because its snapshot could not be built.
            // The step itself is the thing being recorded; losing the detail
            // costs the frozen view, losing the row costs the audit trail.
            log.warn("Handover snapshot for item {} could not be captured: {}", item.getId(), ex.toString());
        }
        return payload;
    }

    @SuppressWarnings("unchecked")
    private static int lineCount(PayrollRunItemHandover h) {
        Object lines = h.getPayload().get("lines");
        return lines instanceof List<?> list ? list.size() : 0;
    }

    /**
     * What a restricted reader gets once the payroll is no longer theirs to change.
     *
     * <p>The owner's rule: after a handover a supervisor always opens the payroll
     * AS THEY SUBMITTED IT, and nothing is recalculated for them. So this serves
     * the stored document, passed through the same per-line filter as the live
     * view, with the totals re-evaluated over the lines that survive it. Back in
     * DRAFT the frozen view stops applying and the live filtered one takes over
     * again, which is the same rule read from the other end.
     *
     * <p>Empty means "no frozen view applies" and the caller should serve the
     * live response: payroll itself always sees live figures, a DRAFT has not
     * been handed over yet, and a handover recorded before snapshots existed has
     * nothing to replay. Falling back is deliberate — a payroll that cannot be
     * replayed should still open.
     *
     * <p>NOT A DIFFERENT SET OF NUMBERS FROM THE ONE THEY SUBMITTED. There is no
     * marker saying something changed afterwards; whether it did is payroll's
     * business, and the supervisor's screen is a clean picture of their own
     * handover.
     *
     * <p>One consequence worth stating: the snapshot carries the display names in
     * the language it was submitted in, so {@code ?locale=} cannot be honoured
     * here. The document stays internally consistent — {@code resolvedLocale}
     * travels with it and the renderer follows that — it simply comes out in the
     * language of the handover.
     */
    @Transactional(readOnly = true)
    @SuppressWarnings("unchecked")
    public Optional<Map<String, Object>> frozenDetails(Long monthlyReportId) {
        if (!payrollVisibilityPolicy.isRestrictedUser()) {
            return Optional.empty();
        }
        PayrollRunItem item = payrollRunItemRepository.findByMonthlyReport_Id(monthlyReportId).orElse(null);
        if (item == null
                || (!STATUS_APPROVED.equals(item.getStatus())
                        && !STATUS_SENT.equals(item.getStatus())
                        && !STATUS_LOCKED.equals(item.getStatus()))) {
            return Optional.empty();
        }

        // The last step somebody stood behind — approved, sent, or the legacy
        // SUBMITTED — not the last step of any kind: a return to draft followed
        // by a fresh approval replaces the picture, and a RETURNED row is not
        // one somebody handed over.
        java.util.Set<String> frozenSteps = java.util.Set.of(
                PayrollRunItemHandover.EVENT_SENT,
                PayrollRunItemHandover.EVENT_APPROVED,
                PayrollRunItemHandover.EVENT_SUBMITTED);
        return handoverRepository.findByPayrollRunItemIdOrderByOccurredAtDesc(item.getId()).stream()
                .filter(h -> frozenSteps.contains(h.getEvent()))
                .findFirst()
                .map(h -> h.getPayload().get("detail"))
                .filter(Map.class::isInstance)
                .map(detail -> frozenPayrollView.filtered(
                        (Map<String, Object>) detail,
                        payrollVisibilityPolicy.visibleStatus(item.getStatus()),
                        resolvePermissions(item)));
    }

    /**
     * The payroll exactly as it stood at one handover.
     *
     * <p>Serves the STORED response, never a rebuilt one. Returns empty for a
     * handover recorded before snapshots existed, and for a reader who may not
     * see amounts — a stored payroll is still a payroll, and until per-line
     * access is configurable the blunt rule stands.
     */
    @Transactional(readOnly = true)
    public Optional<Map<String, Object>> getHandoverSnapshot(Long handoverId) {
        if (!payrollVisibilityPolicy.canSeeAmounts()) {
            return Optional.empty();
        }
        return handoverRepository.findById(handoverId)
                .map(h -> h.getPayload().get("detail"))
                .filter(Map.class::isInstance)
                .map(d -> (Map<String, Object>) d);
    }

    /** Who did it, for the screen. Null id or a removed user reads as unknown. */
    private String actorName(Long actorId) {
        if (actorId == null) return null;
        return userRepository.findById(actorId)
                .map(com.aleksandarparipovic.marel_app.user.User::getFullName)
                .orElse(null);
    }

    /**
     * Append one step, with the figures as they stand at this instant.
     *
     * <p>The totals are copied rather than referenced: the item keeps moving
     * afterwards, and the whole point of the row is to say what it said now.
     */
    private void recordHandover(PayrollRunItem item, String event, String before, String after, String note) {
        handoverRepository.save(PayrollRunItemHandover.builder()
                .payrollRunItemId(item.getId())
                .event(event)
                .actorId(currentUserService.getCurrentUserId())
                .occurredAt(OffsetDateTime.now())
                .statusBefore(before)
                .statusAfter(after)
                .totalNetEarnings(item.getTotalNetEarnings())
                .netPayableAmount(item.getNetPayableAmount())
                .payload(handoverPayload(item))
                .note(note == null || note.isBlank() ? null : note.trim())
                .build());
    }

    /** Undo a lock. Separate operation, separate permission, separate audit entry. */
    @Transactional
    public PayrollRunItem unlock(Long id) {
        markHumanDecision(id);
        PayrollRunItem item = payrollRunItemRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Stavka obračuna nije pronađena (id: " + id + ")."));

        if (!STATUS_LOCKED.equals(item.getStatus())) {
            return item;
        }

        // Back to SENT, not DRAFT: unlocking undoes exactly one step, the lock.
        // Dropping further would also silently undo the supervisors' handover,
        // which is a different decision with a different owner — that is what
        // returnToDraft is for.
        //
        // needs_recalculation, not a recalculation here: unlocking says the month is
        // open again, and what it should now say is decided by whoever opens it.
        item.setStatus(STATUS_SENT);
        item.setLockedAt(null);
        item.setLockedBy(null);
        item.setNeedsRecalculation(true);
        item.setUpdatedAt(OffsetDateTime.now());

        PayrollRunItem reopened = payrollRunItemRepository.save(item);

        // The figures here are the ones AS FROZEN: the item is marked stale but
        // not yet recalculated, so this step records what the locked month said
        // rather than what it is about to say.
        recordHandover(reopened, PayrollRunItemHandover.EVENT_UNLOCKED,
                STATUS_LOCKED, STATUS_SENT, null);

        log.info("PayrollRunItem {} unlocked by user {}", id, currentUserService.getCurrentUserId());
        return reopened;
    }

    // ─── Details view ───────────────────────────────────────────────────────

    @Transactional
    public PayrollRunItemDetailResponse getDetails(Long monthlyReportId) {
        return getDetails(monthlyReportId, null);
    }

    /**
     * @param requestedLocale the language for category and adjustment display
     *                        names. {@code null} falls back to the employee's
     *                        own {@code preferred_locale}, which is what payroll
     *                        documents are produced in.
     *
     * <p>The locale selects display names and nothing else. Every amount on this
     * response is identical in every locale — the translation maps are read
     * strictly after the calculation.
     */
    @Transactional
    public PayrollRunItemDetailResponse getDetails(Long monthlyReportId, String requestedLocale) {
        // Every status is readable here, the director's included (owner's
        // decision, 2026-11-29). Writes on a payroll not yet handed over stay
        // refused to the director — see refuseIfClosedForCaller.
        findOrJoinStartedMonth(monthlyReportId);
        return getDetails(monthlyReportId, requestedLocale, true);
    }

    /**
     * The payroll item of this monthly report — created on the spot when the
     * report has none but its month's payroll is already running.
     *
     * <p>Repairs kartoni that appeared in a running month before a new karton
     * joined it automatically (see {@code EmployeeRecordService.joinStartedPayrollMonth}),
     * and any whose after-commit initialization lost a race: the report and its
     * figures existed, and the screen said only "Nije moguće učitati obračun".
     *
     * <p>A month nobody has started is NOT started from here — that is a person's
     * decision — so the refusal names the month and the client offers the step.
     */
    private PayrollRunItem findOrJoinStartedMonth(Long monthlyReportId) {
        Optional<PayrollRunItem> existing = payrollRunItemRepository.findByMonthlyReport_Id(monthlyReportId);
        if (existing.isPresent()) {
            PayrollRunItem item = existing.get();
            // Archived when its worker's obračun stopped being kept: hidden
            // everywhere, so not opened from the karton either.
            if (item.getArchivedAt() != null && !item.getEmployee().isPayrollTracked()) {
                throw new com.aleksandarparipovic.marel_app.payroll_run.PayrollNotTrackedException(
                        item.getEmployee().getFullName());
            }
            return item;
        }
        MonthlyReport report = monthlyReportRepository.findById(monthlyReportId)
                .orElseThrow(() -> new jakarta.persistence.EntityNotFoundException(
                        "Mesečni izveštaj nije pronađen (id: " + monthlyReportId + ")."));
        com.aleksandarparipovic.marel_app.employee.Employee worker = report.getEmployeeRecord().getEmployee();
        if (!worker.isPayrollTracked()) {
            throw new com.aleksandarparipovic.marel_app.payroll_run.PayrollNotTrackedException(worker.getFullName());
        }
        int year = report.getStartDate().getYear();
        int month = report.getStartDate().getMonthValue();
        if (!payrollRunInitializationService.isMonthStarted(year, month)) {
            throw new com.aleksandarparipovic.marel_app.payroll_run.PayrollMonthNotStartedException(year, month);
        }
        payrollRunInitializationService.initializePayrollForMonthlyReport(report, currentUserService.getCurrentUserId());
        return payrollRunItemRepository.findByMonthlyReport_Id(monthlyReportId)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Stavka obračuna nije pronađena za mesečni izveštaj (id: " + monthlyReportId + ")."));
    }

    /**
     * "Pokreni obračun za mesec", asked from one employee's payroll screen: starts
     * the payroll of the month this monthly report belongs to, for every karton
     * of that month.
     */
    public void startMonthOf(Long monthlyReportId) {
        MonthlyReport report = monthlyReportRepository.findById(monthlyReportId)
                .orElseThrow(() -> new jakarta.persistence.EntityNotFoundException(
                        "Mesečni izveštaj nije pronađen (id: " + monthlyReportId + ")."));
        payrollRunInitializationService.startMonth(
                report.getStartDate().getYear(),
                report.getStartDate().getMonthValue(),
                currentUserService.getCurrentUserId());
    }

    /**
     * @param applyFieldAccess false builds the document as payroll would see it,
     *                         whoever is asking. Exactly one caller wants that:
     *                         the handover snapshot, which must record what was
     *                         handed over rather than what the person handing it
     *                         over happened to be shown. Who may read that record
     *                         back is decided on read, as everywhere else.
     */
    @Transactional
    protected PayrollRunItemDetailResponse getDetails(Long monthlyReportId, String requestedLocale,
                                                     boolean applyFieldAccess) {
        PayrollRunItem item = payrollRunItemRepository.findByMonthlyReport_Id(monthlyReportId)
                .orElseThrow(() -> new IllegalArgumentException("Stavka obračuna nije pronađena za mesečni izveštaj (id: " + monthlyReportId + ")."));

        // version check — recalculate if monthly report has advanced
        item = getForPayrollAccess(item.getId());

        String locale = AppLocales.normalize(
                requestedLocale != null ? requestedLocale : employeeLocaleFor(item));

        // Two queries, once per response — never one per category or per
        // adjustment inside the loops below.
        Map<Long, String> workCodeNames = workCodeCategoryNameResolver.translationsFor(locale);
        Map<Long, String> adjustmentNames = payrollAdjustmentCategoryNameResolver.translationsFor(locale);

        // Only what pertains to this employee. Rows a run was initialised with
        // before the employee moved onto a restricted scheme are filtered out
        // here rather than deleted, so the payslip is right immediately and the
        // data stays recoverable.
        //
        // ANYTHING WITH ACTIVITY IS ALWAYS SHOWN, even if the scheme now excludes
        // it. Hiding recorded work would turn a display rule into missing money
        // on a document somebody is paid from. Only empty rows are dropped.
        PayrollSchemeScope scope = scopeFor(item);

        // Resolved once for the whole response — never once per line.
        Map<String, PayrollFieldAccessService.Access> lineAccess =
                applyFieldAccess && payrollVisibilityPolicy.isRestrictedUser()
                        ? fieldAccessService.accessForCurrentUser()
                        : Map.of();

        List<PayrollRunItemCategoryDetailDto> categories =
                payrollRunItemCategoryRepository.findByPayrollRunItemIdWithWorkCodeCategory(item.getId())
                        .stream()
                        .filter(c -> scope.allowsWorkCategory(c.getWorkCodeCategory().getId())
                                || hasActivity(c))
                        .map(c -> new PayrollRunItemCategoryDetailDto(c, workCodeNames))
                        .toList();

        // Each line carries the SCHEME's resolved answer — visible, editable,
        // required, forced to zero — so the client renders from data instead of
        // knowing what a foreign or commercial employee is. Lines the scheme
        // excludes are dropped here; everything else arrives with its own policy
        // attached, including the ones that are visible and always zero.
        java.util.function.Function<PayrollAdjustment, PayrollAdjustmentDetailDto> toLine =
                a -> new PayrollAdjustmentDetailDto(a, adjustmentNames,
                        scope.componentConfig(a.getPayrollAdjustmentCategory().getId()),
                        // A line this reader may read but not change arrives
                        // read-only, so the refusal never has to happen after
                        // somebody has typed into it.
                        mayEditLine(applyFieldAccess, lineAccess, a),
                        // And one they may not read at all keeps its place on the
                        // payroll, without its figures.
                        !mayViewLine(applyFieldAccess, lineAccess, a));

        List<PayrollAdjustmentSectionDto> adjustments =
                payrollAdjustmentRepository.findByPayrollRunItemIdWithCategory(item.getId())
                        .stream()
                        .filter(a -> scope.allowsAdjustmentCategory(
                                a.getPayrollAdjustmentCategory().getId()))
                        .map(toLine)
                        .collect(java.util.stream.Collectors.groupingBy(
                                dto -> dto.getSectionCode() != null ? dto.getSectionCode() : ""
                        ))
                        .entrySet().stream()
                        .map(entry -> {
                            List<PayrollAdjustmentDetailDto> sorted = entry.getValue().stream()
                                    .sorted(java.util.Comparator.comparingInt(
                                            d -> d.getSortOrder() != null ? d.getSortOrder() : Integer.MAX_VALUE))
                                    .toList();
                            Integer sectionOrder = sorted.stream()
                                    .map(PayrollAdjustmentDetailDto::getSectionOrder)
                                    .filter(java.util.Objects::nonNull)
                                    .findFirst().orElse(Integer.MAX_VALUE);
                            return new PayrollAdjustmentSectionDto(entry.getKey(), sectionOrder, sorted);
                        })
                        .sorted(java.util.Comparator.comparingInt(PayrollAdjustmentSectionDto::getSectionOrder))
                        .toList();

        // What somebody took off. A category the scheme excludes stays out here
        // too: there would be nothing to put back.
        List<PayrollAdjustmentDetailDto> removedAdjustments =
                payrollAdjustmentRepository.findRemovedByPayrollRunItemId(item.getId())
                        .stream()
                        .filter(a -> scope.allowsAdjustmentCategory(
                                a.getPayrollAdjustmentCategory().getId()))
                        .map(toLine)
                        .toList();

        PayrollRunItemPermissionsDto permissions = resolvePermissions(item);

        PayrollRunItemResponse summary = new PayrollRunItemResponse(item);

        /*
         * Withheld on the SERVER, not hidden by the browser, so there is nothing
         * left in the network tab to read. Outside the restricted-user block
         * below on purpose: this one is not a payroll-visibility question that a
         * role can be granted from the settings screen — it is the director's
         * own note, and only administrators hold it.
         */
        if (!permissionService.hasPermission(AppPermission.PAYROLL_DIRECTOR_NOTE)) {
            summary.setDirectorNote(null);
        }
        // Resolved at the period's LAST day, matching how MonthlyRecalcService caps
        // approved_performance_rate. Reading it at now() would draw an old month
        // against today's ceiling.
        if (item.getPeriod() != null) {
            summary.setMaxEfficiencyPercent(appSettingService.getMaxEfficiencyPercentOn(
                    item.getPeriod().withDayOfMonth(item.getPeriod().lengthOfMonth())));
        }

        /*
         * A READER WHO MAY NOT SEE EVERY LINE GETS TOTALS THAT MATCH WHAT THEY SEE.
         *
         * Not a second rule: PayrollTotals is the same expression the engine
         * evaluates, given fewer terms. If a = X + Y - Z and Y is not theirs,
         * they get a = X - Z — a figure they can check by adding up the screen,
         * instead of one that hangs there unexplained.
         *
         * THE LINE STAYS, ONLY ITS FIGURES GO. Dropping the row would invent a
         * payroll with fewer lines than the real one, and somebody comparing two
         * screens would be looking at two different documents. The row keeps its
         * name and its place, and arrives without amounts — which the server
         * withholds rather than the browser hiding, so nothing is left in the
         * network tab to read.
         */
        boolean partialView = adjustments.stream()
                .flatMap(section -> section.getAdjustments().stream())
                .anyMatch(PayrollAdjustmentDetailDto::isValueHidden);

        if (applyFieldAccess && payrollVisibilityPolicy.isRestrictedUser()) {
            Map<String, PayrollFieldAccessService.Access> access = lineAccess;

            List<PayrollAdjustment> visibleEntities =
                    payrollAdjustmentRepository.findByPayrollRunItemIdWithCategory(item.getId()).stream()
                            .filter(a -> scope.allowsAdjustmentCategory(a.getPayrollAdjustmentCategory().getId()))
                            .filter(a -> access.getOrDefault(
                                    a.getPayrollAdjustmentCategory().getCode(),
                                    new PayrollFieldAccessService.Access(false, false)).canView())
                            .toList();

            PayrollTotals visible = PayrollTotals.of(
                    payrollRunItemCategoryRepository.findByPayrollRunItemIdWithWorkCodeCategory(item.getId()),
                    visibleEntities,
                    item.getPreviousNetPayableAmount());

            summary.setTotalNetEarnings(visible.totalNetEarnings());
            summary.setPreviouslyPaidAmount(visible.previouslyPaidAmount());
            summary.setCurrentBalanceAmount(visible.currentBalanceAmount());
            summary.setNetPayableAmount(visible.netPayableAmount());

            // The two headline figures are themselves configurable: a role may be
            // allowed to read the lines and still not the payout.
            if (!access.getOrDefault(PayrollFieldAccessService.FIELD_NET_PAYABLE,
                    new PayrollFieldAccessService.Access(false, false)).canView()) {
                summary.setNetPayableAmount(null);
            }
            if (!access.getOrDefault(PayrollFieldAccessService.FIELD_TOTAL_NET_EARNINGS,
                    new PayrollFieldAccessService.Access(false, false)).canView()) {
                summary.setTotalNetEarnings(null);
            }
            if (!access.getOrDefault(PayrollFieldAccessService.FIELD_HOURLY_RATE,
                    new PayrollFieldAccessService.Access(false, false)).canView()) {
                summary.setHourlyRate(null);
            }

            // Said when anything was actually withheld — a hidden line's figures
            // or one of the headline totals. A role granted everything is not
            // shown a warning about nothing.
            partialView = partialView
                    || summary.getNetPayableAmount() == null
                    || summary.getTotalNetEarnings() == null;
        }

        // Worked minutes priced at zero because no rate is in force — a missing
        // input, not a masked figure. A rate somebody deliberately typed as zero
        // (an override) is a decision, not an omission, so it is excluded.
        boolean missingHourlyRate = safe(item.getTotalWorkMinutes()) > 0
                && !Boolean.TRUE.equals(item.getHourlyRateOverridden())
                && item.effectiveHourlyRate().compareTo(BigDecimal.ZERO) == 0;

        // The 5 months before this one, oldest first — the order the chart draws
        // them in. Only LOCKED months come back, each with its applied ocena or
        // null; the current month's own mark is on the summary and NOT repeated.
        List<com.aleksandarparipovic.marel_app.payroll_run_item.dto.PayrollMarkHistoryDto> markHistory =
                item.getEmployee() == null || item.getPeriod() == null
                        ? List.of()
                        : payrollRunItemRepository
                                .findLockedMarkHistoryBetween(item.getEmployee().getId(),
                                        item.getPeriod().minusMonths(5), item.getPeriod())
                                .stream()
                                .map(r -> new com.aleksandarparipovic.marel_app.payroll_run_item.dto
                                        .PayrollMarkHistoryDto(r.getPeriod(), r.getMark()))
                                .sorted(java.util.Comparator.comparing(
                                        com.aleksandarparipovic.marel_app.payroll_run_item.dto
                                                .PayrollMarkHistoryDto::getPeriod))
                                .toList();

        return new PayrollRunItemDetailResponse(
                summary,
                categories,
                adjustments,
                permissions,
                locale,
                partialView,
                missingHourlyRate,
                markHistory,
                removedAdjustments
        );
    }

    // ─── One's own payslips ─────────────────────────────────────────────────

    /**
     * The finished payroll months of ONE worker, for that worker.
     *
     * <p>Separate from {@link #getRecentByEmployee} rather than a parameter on
     * it, because the two answer different questions to different people.
     * {@code getRecentByEmployee} shows a clerk what state an employee's recent
     * months are in, and masks the figures by role. This one answers "which
     * payslips are mine" and is reached only through a route that has already
     * established that the caller IS this employee — so the id must come from
     * the session, never from the request.
     *
     * <p>LOCKED only. See {@code findLockedByEmployeeId}: an unfinished month is
     * not a document anybody should be handed.
     */
    @Transactional(readOnly = true)
    public List<MyPayrollSummaryDto> lockedPayrollsOf(Long employeeId) {
        return payrollRunItemRepository.findLockedByEmployeeId(employeeId).stream()
                .map(MyPayrollSummaryDto::new)
                .toList();
    }

    /**
     * One worker's OWN payslip, complete.
     *
     * <p><b>Why this exists at all.</b> {@link PayrollVisibilityPolicy} withholds
     * amounts from every role but payroll's own, and per-line access narrows it
     * further. That is right for a supervisor reading somebody else's month — and
     * wrong for the one document the person being paid is entitled to in full.
     * The payslip is the paper payroll hands them; it cannot arrive with the
     * figures removed.
     *
     * <p><b>Why it does not simply relax the policy.</b> {@code canSeeAmounts()}
     * does not only decide what is READ: {@code isRestrictedUser()} guards the
     * writes as well (see {@link #patch} and {@link #resolvePermissions}). Making
     * it answer "yes" for one's own payroll would hand the reader edit rights on
     * it as a side effect. So the exception is made here, on one read path, and
     * nothing about the policy moves.
     *
     * <p>Two conditions, both required, answered with ONE message so that the
     * refusal cannot be used to learn whether a given month exists:
     * <ul>
     *   <li>the payroll is this employee's;
     *   <li>it is LOCKED — finished, and no longer able to change under them.
     * </ul>
     *
     * <p>The response comes back with every permission false. Not because the
     * server would accept a write otherwise — a LOCKED item refuses every edit,
     * from anybody — but because a document about oneself is a document, not a
     * screen with actions on it, and the client should have nothing to offer.
     *
     * @param employeeId the worker resolved from the SESSION. A caller-supplied
     *                   id here would make this endpoint read any payslip in the
     *                   factory.
     */
    @Transactional
    public PayrollRunItemDetailResponse ownDetails(Long monthlyReportId, Long employeeId, String requestedLocale) {
        PayrollRunItem item = payrollRunItemRepository.findByMonthlyReport_Id(monthlyReportId).orElse(null);

        boolean mine = item != null
                && item.getEmployee() != null
                && item.getEmployee().getId().equals(employeeId);

        if (!mine || !STATUS_LOCKED.equals(item.getStatus())) {
            throw new org.springframework.security.access.AccessDeniedException(
                    "Ovaj obračun nije vaš ili još nije zaključan.");
        }

        // applyFieldAccess=false — the document as payroll produced it. The
        // per-line configuration says which lines a ROLE may read on somebody
        // else's payroll; it has no answer for one's own, and applying it here
        // would hand the worker a payslip with holes where their own money is.
        PayrollRunItemDetailResponse full = getDetails(monthlyReportId, requestedLocale, false);

        return new PayrollRunItemDetailResponse(
                full.getSummary(),
                full.getCategories(),
                full.getAdjustments(),
                // Every one false: a document about oneself is a document, not a
                // screen with actions on it. Six now — canEditItem joined them.
                new PayrollRunItemPermissionsDto(false, false, false, false, false, false, false),
                full.getResolvedLocale(),
                // Nothing was withheld, so nothing to warn about. Taken from the
                // response rather than written as false, so that if the document
                // ever does come back partial the warning travels with it.
                full.isPartialView(),
                // A missing rate is a fact about the payroll, not about who is
                // reading it — it travels onto one's own payslip like any other.
                full.isMissingHourlyRate(),
                // One's own marks, like every other figure on one's own payslip.
                full.getMarkHistory(),
                // What was taken off before the month was finished is payroll's
                // working, not part of the document the worker is handed.
                List.of());
    }

    /**
     * The employee's hourly rate on {@code pricingDate}, or {@code null} when
     * neither source has one.
     *
     * <p>{@code null} means "not configured", and the caller leaves the existing
     * system rate alone. It deliberately does NOT mean zero: an employee with no
     * rate is calculated at whatever the item already carries, which for most of
     * this database is 0 and must stay 0.
     */
    private BigDecimal hourlyRateFor(PayrollRunItem item, LocalDate pricingDate) {
        if (item.getEmployee() == null) {
            return null;
        }
        Long employeeId = item.getEmployee().getId();

        Optional<BigDecimal> fromHistory = employeePayrollValueService.numericValueOn(
                employeeId, EmployeePayrollValueCodes.HOURLY_RATE, pricingDate);
        if (fromHistory.isPresent()) {
            return fromHistory.get();
        }

        // Nothing in force on the month's first day. An employee who STARTED
        // mid-month has their first rate period beginning after the 1st, so the
        // strict lookup above misses it and the month would fall through to the
        // legacy column or zero — pricing worked days at nothing. Take the first
        // rate in force at any point during the month instead: the rate they were
        // actually on once they began. A raise mid-month is unaffected, because
        // that path always has a rate in force on the 1st and never reaches here.
        YearMonth month = YearMonth.from(pricingDate);
        Optional<BigDecimal> firstInMonth = employeePayrollValueService.firstNumericValueInMonth(
                employeeId, EmployeePayrollValueCodes.HOURLY_RATE, month.atDay(1), month.atEndOfMonth());
        if (firstInMonth.isPresent()) {
            log.debug("Employee {} has no HOURLY_RATE in force on {} but a period begins later "
                    + "that month — pricing {} at the first in-month rate", employeeId, pricingDate, month);
            return firstInMonth.get();
        }

        BigDecimal fromEmployee = item.getEmployee().getHourlyRate();
        if (fromEmployee != null) {
            log.debug("Employee {} has no HOURLY_RATE in force on {} — falling back to "
                    + "employees.hourly_rate, which is not period-correct", employeeId, pricingDate);
        }
        return fromEmployee;
    }

    /** True when a category row carries real work, whatever the scheme says today. */
    private boolean hasActivity(PayrollRunItemCategory category) {
        return safe(category.getTotalMinutes()) > 0
                || safe(category.getTotalQuantity()) > 0
                || (category.getAmount() != null && category.getAmount().compareTo(BigDecimal.ZERO) != 0);
    }

    /** The scheme scope for one item's own payroll month; null means unrestricted. */
    private PayrollSchemeScope scopeFor(PayrollRunItem item) {
        MonthlyReport mr = item.getMonthlyReport();
        if (mr == null || mr.getStartDate() == null || mr.getEndDate() == null || item.getEmployee() == null) {
            return null;
        }
        return payrollSchemeScopeService.scopeFor(
                item.getEmployee().getId(), mr.getStartDate(), mr.getEndDate());
    }

    /**
     * The locale a payroll document for this item should be produced in.
     *
     * <p>The EMPLOYEE's preference, not the clerk's: a payslip is a document
     * about the employee. Never derived from is_foreigner or the compensation
     * scheme.
     */
    private String employeeLocaleFor(PayrollRunItem item) {
        MonthlyReport mr = item.getMonthlyReport();
        if (mr == null || mr.getEmployeeRecord() == null || mr.getEmployeeRecord().getEmployee() == null) {
            return AppLocales.DEFAULT;
        }
        return mr.getEmployeeRecord().getEmployee().getPreferredLocale();
    }

    // ─── Patch ──────────────────────────────────────────────────────────────

    // Stable calculation_key values - must match payroll_adjustment_categories.calculation_key in DB
    // category code values — must match payroll_adjustment_categories.code in DB
    private static final String CAT_CODE_TRANSPORT     = "TRANSPORT_ALLOWANCE";
    private static final String CAT_CODE_BONUS         = "MONTHLY_BONUS";
    private static final String CAT_CODE_FIXED_SALARY  = "FIXED_SALARY";
    private static final String CAT_CODE_PHONE_CURRENT_MONTH = "PHONE_CURRENT_MONTH";
    /** The carrier for hand-added lines (V62): never seeded, named by the person. */
    private static final String CUSTOM_CATEGORY_CODE   = "CUSTOM";
    private static final String SECTION_SETTLEMENTS    = "SETTLEMENTS";
    private static final String SECTION_ADDITIONS      = "ADDITIONS";

    @Transactional
    public PayrollRunItemDetailResponse patch(Long id, PayrollRunItemPatchRequest req) {
        PayrollRunItem item = payrollRunItemRepository.findByIdWithMonthlyReport(id)
                .orElseThrow(() -> new IllegalArgumentException("Stavka obračuna nije pronađena (id: " + id + ")."));

        /*
         * A locked payroll does not move — for anybody, through any door.
         *
         * ConflictException rather than IllegalStateException: this is a refusal
         * the caller can act on, and it used to leave the screen with a 500 and
         * an English sentence out of a stack trace.
         */
        if (STATUS_LOCKED.equals(item.getStatus())) {
            throw new ConflictException("Obračun je zaključan i više se ne menja.");
        }

        // LAYER B — once approved, the supervisor has said the month is finished,
        // and once sent, it is payroll's. Payroll may still correct a SENT month;
        // the supervisor may not, and for them the way back is return-to-draft
        // (before sending) or a change request (after).
        refuseIfClosedForCaller(item);

        // LAYER A — what a caller may not SEE, they may not WRITE. The amounts are
        // already withheld from the response for these roles; accepting them on
        // the way in would let somebody set a figure they cannot read, which is a
        // worse hole than the one hiding it closed.
        refuseHiddenMoneyEdits(req);

        // ── 1. Simple fields (no cascade) ────────────────────────────────────
        if (req.getNote() != null) {
            item.setNote(req.getNote());
        }

        /*
         * The director's note. Refused LOUDLY rather than ignored: somebody who
         * types a sentence and gets a silent success believes it is on the
         * payslip. The same rule the hourly rate follows.
         */
        if (req.isDirectorNotePresent()) {
            if (!permissionService.hasPermission(AppPermission.PAYROLL_DIRECTOR_NOTE)) {
                throw new ConflictException("Nemate pravo da menjate napomenu direktora.");
            }
            String value = req.getDirectorNote();
            item.setDirectorNote(value == null || value.isBlank() ? null : value);
        }
        // The current month's phone is edited on its LINE, through the adjustments
        // array — PHONE_CURRENT_MONTH is a MANUAL category whose editable input IS
        // the amount. The column beside it is gone; the line is what next month's
        // initialisation reads to raise PHONE_PREVIOUS_MONTH.
        //
        // WHETHER IT REDUCES PAY IS STILL UNANSWERED (OPEN-12) and nothing here
        // changes it: PHONE_CURRENT_MONTH reaches no total today, exactly as
        // before. Where the figure is stored and what it does to the balance are
        // two different questions.
        refuseEditsToExcludedCategories(item, req);
        markHumanDecision(id);

        if (req.getManualAdjustedMinutes() != null) {
            // The correction is a ROW now, not an integer on the item. The column
            // is kept in step until it is dropped, exactly as the meal and
            // transport columns are.
            syncManualTimeCorrection(item, req.getManualAdjustedMinutes(),
                    req.getManualAdjustedMinutesReason());
            int base = item.getTotalWorkMinutes() != null ? item.getTotalWorkMinutes() : 0;
            item.setTotalPayrollMinutes(base + payableMinuteCorrectionFor(item.getId()));
        }

        // ── 2. mealAllowanceUnitAmount → recalc totalMealAllowanceAmount ─────
        // null = reset to system value; value == system = overridden false; value != system = overridden true
        // The meal price and the transport total are edited ON THEIR LINES now.
        // These two branches wrote the mirror columns and left the recalculation to
        // copy them across; with the line as the source that was one write too many
        // and one more place for the two to disagree. See applyAdjustmentPatch.
        // ── 3. totalTransportAllowanceAmount → sync TRANSPORT adj ─────────────
        // The bonus is edited ON ITS LINE now, both parts of it: baseAmount and
        // correctionAmount in the adjustments array. These branches wrote the item
        // columns and left the recalculation to copy them across.
        // ── 5. Individual adjustment patches ─────────────────────────────────
        if (req.getAdjustments() != null && !req.getAdjustments().isEmpty()) {
            PayrollSchemeScope patchScope = scopeFor(item);
            for (AdjustmentPatchDto adjPatch : req.getAdjustments()) {
                PayrollAdjustment adj = payrollAdjustmentRepository.findByIdWithCategory(adjPatch.getId())
                        .orElseThrow(() -> new IllegalArgumentException("Korekcija obračuna nije pronađena (id: " + adjPatch.getId() + ")."));

                if (!adj.getPayrollRunItem().getId().equals(id)) {
                    throw new IllegalArgumentException(
                            "Korekcija obračuna (id: " + adjPatch.getId() + ") ne pripada stavci obračuna (id: " + id + ").");
                }

                // WHAT MAY BE EDITED IS ENFORCED HERE, NOT IN THE UI.
                //
                // Until now allow_override was decoration: the flag said FALSE on
                // meal and transport while both were edited every day, because the
                // patch went through the item columns where nothing read it. A rule
                // only the client honours is a rule anybody with the API can ignore.
                EffectiveComponentConfig config = patchScope.componentConfig(
                        adj.getPayrollAdjustmentCategory().getId());
                refuseUneditableLine(adj, adjPatch);
                if (adj.getArchivedAt() != null) {
                    throw new ConflictException(
                            "Stavka je uklonjena sa obračuna. Vratite je da biste je menjali.");
                }
                applyAdjustmentPatch(adj, adjPatch, config);

                adj.setUpdatedAt(OffsetDateTime.now());
                payrollAdjustmentRepository.save(adj);
            }
        }

        // ── 6. SETTLEMENTS recalculation (now handled inside recalculateSummaryTotals) ─
        // No explicit call needed — recalculateSummaryTotals() at step 8 covers everything.

        // ── 7. totalNetEarnings OR hourlyRate branch ──────────────────────────
        if (req.getTotalNetEarnings() != null) {
            // totalNetEarnings mode: force hourlyRate=0, zero all categories,
            // then set FIXED_SALARY = netEarnings - meal - SUM(applied ADDITIONS excl. FIXED_SALARY)
            BigDecimal netEarnings = req.getTotalNetEarnings().setScale(2, RoundingMode.HALF_UP);
            item.setTotalNetEarnings(netEarnings);
            // A typed zero, so it survives recalculation like any other typed
            // rate. Clearing the mark with it: this item is no longer paid by the
            // hour at all, and leaving the mark in force would multiply a zero
            // and read as though it still did something.
            item.setHourlyRateManual(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
            clearAppliedMark(item);
            applyDerivedHourlyRate(item);
            recalculateCategoriesForHourlyRate(id, item.getHourlyRate());

            // Every applied earning except FIXED_SALARY itself, which is the figure
            // being solved for. Meal is no longer subtracted separately: it is a
            // GROSS_PLUS line like any other and is already in this sum. Subtracting
            // it again — as the old ADDITIONS-based version had to, because meal
            // sits in section MEAL — would now take it off twice.
            BigDecimal otherEarnings = payrollAdjustmentRepository
                    .findByPayrollRunItemIdWithCategory(id)
                    .stream()
                    .filter(a -> Boolean.TRUE.equals(a.getIsApplied())
                            && PayrollAdjustmentSection.DIRECTION_PLUS.equals(
                                    a.getPayrollAdjustmentCategory().getSection().getDirection())
                            && !CAT_CODE_FIXED_SALARY.equals(a.getPayrollAdjustmentCategory().getCode()))
                    .map(a -> a.getAmount() != null ? a.getAmount() : BigDecimal.ZERO)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);

            BigDecimal fixedValue = netEarnings.subtract(otherEarnings)
                    .setScale(2, RoundingMode.HALF_UP);
            updateAdjustmentByCategoryCode(id, CAT_CODE_FIXED_SALARY, fixedValue, true);

        } else if (req.isHourlyRatePresent()) {
            /*
             * The typed value goes to hourly_rate_manual, NOT to hourly_rate.
             * hourly_rate is derived from it and is written by
             * applyDerivedHourlyRate; writing it here directly would be the bug
             * this split exists to prevent — a mark applied afterwards would
             * multiply a figure that already had a mark in it.
             *
             * Explicit null = RESET: take the system rate again. A typed figure
             * that EQUALS the system rate is also stored as null, so that typing
             * the system value still reads as "not overridden" — the behaviour
             * hourly_rate_overridden had before it became a derived flag.
             */
            BigDecimal typed = req.getHourlyRate() != null
                    ? req.getHourlyRate().setScale(2, RoundingMode.HALF_UP)
                    : null;

            if (typed != null && item.getHourlyRateSystem() != null
                    && typed.compareTo(item.getHourlyRateSystem()) == 0) {
                typed = null;
            }

            /*
             * A typed rate ENDS the mark's effect.
             *
             * The alternative — keeping it applied and multiplying the new
             * figure — is how a rate gets multiplied twice without anybody
             * noticing. And leaving it applied while ignoring it would make
             * "vrati na prethodnu vrednost" restore a value from before this
             * edit, which is not the value anybody was looking at. The mark
             * itself is kept, so it can be applied again deliberately.
             */
            clearAppliedMark(item);

            item.setHourlyRateManual(typed);
            applyDerivedHourlyRate(item);
            recalculateCategoriesForHourlyRate(id, item.getHourlyRate());
        }

        // ── 8. Final summary totals & persist ────────────────────────────────
        recalculateSummaryTotals(item);
        item.setUpdatedAt(OffsetDateTime.now());
        payrollRunItemRepository.save(item);

        // ── 9. Propagate phone/netPayable changes to next month's item ────────
        propagateToNextMonthItem(item);

        return getDetails(item.getMonthlyReport() != null ? item.getMonthlyReport().getId() : null);
    }

    // ─── Custom settlement lines ─────────────────────────────────────────────

    /**
     * Add a hand-made SETTLEMENTS line — a second "Isplaćeno" with its own name
     * and its own figure.
     *
     * <p>Lives here and not in PayrollAdjustmentService because adding a line
     * moves the month's totals, and this service is where the totals are
     * recomputed and where the patch's own guards (locked, handed over,
     * per-line field access) already live. The generic adjustments endpoint
     * keeps refusing duplicates; only this door makes custom rows.
     *
     * <p>SETTLEMENTS only, by design and not only by the user's ask: every
     * category in that section is MANUAL, so a custom row there is never
     * addressed by a calculator — the per-category lookups exclude custom rows,
     * and nothing recalculates what a person typed.
     */
    @Transactional
    public void addCustomSettlementLine(Long id, CustomAdjustmentCreateRequest req) {
        PayrollRunItem item = payrollRunItemRepository.findByIdWithMonthlyReport(id)
                .orElseThrow(() -> new IllegalArgumentException("Stavka obračuna nije pronađena (id: " + id + ")."));
        requireOpenForThisCaller(item);

        // No category named — the normal case — means the CUSTOM carrier: the
        // line is whatever its name says it is, and nothing else claims to know.
        PayrollAdjustmentCategory cat = req.getCategoryId() == null
                ? payrollAdjustmentCategoryRepository.findByCode(CUSTOM_CATEGORY_CODE)
                        .orElseThrow(() -> new IllegalStateException(
                                "Šifarnik nema CUSTOM stavku — nedostaje migracija V62."))
                : payrollAdjustmentCategoryRepository.findById(req.getCategoryId())
                        .orElseThrow(() -> new IllegalArgumentException(
                                "Kategorija korekcije obračuna nije pronađena (id: " + req.getCategoryId() + ")."));

        // Data, not a hardcoded section: the šifarnik says where hand-made
        // lines may go — today that is SETTLEMENTS, and opening another
        // section is an UPDATE, not a code change.
        if (!Boolean.TRUE.equals(cat.getSection().getAllowsManualLines())) {
            throw new ConflictException(
                    "Ručno se dodaju samo stavke razduženja.");
        }
        if (!Boolean.TRUE.equals(cat.getIsActive())) {
            throw new ConflictException(
                    "Stavka " + cat.getName() + " više nije aktivna.");
        }
        // The same two answers the patch would demand of this line: the scheme
        // must include the category, and a restricted reader must hold the pen
        // for it.
        PayrollSchemeScope scope = scopeFor(item);
        if (!scope.allowsAdjustmentCategory(cat.getId())) {
            throw new ConflictException(
                    "Ova stavka obračuna nije predviđena za način obračuna ovog zaposlenog.");
        }
        if (payrollVisibilityPolicy.isRestrictedUser()
                && !fieldAccessService.accessTo(cat.getCode()).canEdit()) {
            throw new ConflictException(
                    "Nemate pravo da menjate stavku " + cat.getCode() + " na obračunu.");
        }

        String name = req.getDisplayName() != null ? req.getDisplayName().trim() : "";
        if (name.length() > 120) {
            throw new ConflictException("Naziv stavke može imati najviše 120 znakova.");
        }
        // An empty name is allowed — owner's call (2026-10-09): the line then
        // shows the carrier's own name, the same fallback every renamed row has.

        PayrollAdjustment adj = new PayrollAdjustment();
        adj.setPayrollRunItem(item);
        adj.setPayrollAdjustmentCategory(cat);
        adj.setIsCustom(true);
        // Null when the typed name is the category's own or empty — the line
        // then shows the category name exactly as a system row would,
        // translations included.
        adj.setDisplayName(name.isEmpty() || name.equals(cat.getName()) ? null : name);
        adj.setSystemAmount(BigDecimal.ZERO);
        adj.setAmount(req.getAmount() != null
                ? req.getAmount().setScale(2, RoundingMode.HALF_UP)
                : BigDecimal.ZERO);
        // A person made this line; zero or not, its figure is an answer.
        adj.setHasManualInput(true);
        adj.setStatus("MANUAL");
        adj.setIsApplied(true);
        adj.setNote(req.getNote() != null && !req.getNote().isBlank() ? req.getNote().trim() : null);
        Long userId = currentUserService.getCurrentUserId();
        if (userId != null) {
            adj.setCreatedBy(referenceProvider.getRequiredReference(
                    com.aleksandarparipovic.marel_app.user.User.class, userId, "createdBy"));
        }
        adj.setCreatedAt(OffsetDateTime.now());
        // At the bottom of the section, under whatever order this payroll has —
        // a new line lands where the eye expects it, and dragging it elsewhere
        // is a separate decision.
        int bottom = payrollAdjustmentRepository
                .findByItemIdAndSectionCode(item.getId(), cat.getSection().getCode()).stream()
                .mapToInt(this::effectiveSortOrder)
                .max().orElse(0);
        adj.setSortOrder(bottom + 10);
        payrollAdjustmentRepository.save(adj);

        markHumanDecision(id);
        recalculateSummaryTotals(item);
        item.setUpdatedAt(OffsetDateTime.now());
        payrollRunItemRepository.save(item);
        propagateToNextMonthItem(item);
    }

    /**
     * Arrange the SETTLEMENTS lines of one payroll, top to bottom.
     *
     * <p>Payroll's own roles only: the order of a payslip is the document's
     * shape, not a figure a per-line grant covers. Writes the LINES' order —
     * 10, 20, 30 … in the given sequence — never the šifarnik's, so March can
     * be arranged without rearranging February, and NULL stays the default
     * (Rata, Telefon za prethodni mesec, Isplaćeno, Isplaćeno drugi deo).
     *
     * <p>A line the screen was not showing (hidden zero) is simply not listed
     * and keeps its own place; the ids sent must all be this item's settlement
     * lines, each at most once.
     */
    @Transactional
    public void reorderSettlementLines(Long id, List<Long> orderedIds) {
        PayrollRunItem item = payrollRunItemRepository.findByIdWithMonthlyReport(id)
                .orElseThrow(() -> new IllegalArgumentException("Stavka obračuna nije pronađena (id: " + id + ")."));
        requireOpenForThisCaller(item);
        if (payrollVisibilityPolicy.isRestrictedUser()) {
            throw new ConflictException("Nemate pravo da menjate redosled stavki obračuna.");
        }
        if (orderedIds == null || orderedIds.isEmpty()) {
            return;
        }
        if (new java.util.HashSet<>(orderedIds).size() != orderedIds.size()) {
            throw new IllegalArgumentException("Ista stavka je navedena više puta.");
        }

        Map<Long, PayrollAdjustment> byId = payrollAdjustmentRepository
                .findByItemIdAndSectionCode(id, SECTION_SETTLEMENTS).stream()
                .collect(java.util.stream.Collectors.toMap(PayrollAdjustment::getId, a -> a));

        int order = 10;
        for (Long adjId : orderedIds) {
            PayrollAdjustment adj = byId.get(adjId);
            if (adj == null) {
                throw new IllegalArgumentException(
                        "Korekcija obračuna (id: " + adjId + ") nije među obračunskim stavkama stavke obračuna (id: " + id + ").");
            }
            adj.setSortOrder(order);
            adj.setUpdatedAt(OffsetDateTime.now());
            payrollAdjustmentRepository.save(adj);
            order += 10;
        }

        // No figure moved, so nothing recalculates — but somebody did arrange
        // this month, and the activity trail should say who.
        markHumanDecision(id);
        item.setUpdatedAt(OffsetDateTime.now());
        payrollRunItemRepository.save(item);
    }

    /** The place a line effectively occupies: its own, else its category's. */
    private int effectiveSortOrder(PayrollAdjustment a) {
        if (a.getSortOrder() != null) {
            return a.getSortOrder();
        }
        Integer cat = a.getPayrollAdjustmentCategory().getSortOrder();
        return cat != null ? cat : 0;
    }

    /**
     * Remove a line from this payroll — ANY line, system or hand-made.
     *
     * <p>An ARCHIVE, not a delete (owner's call, 2026-10-09): the row keeps its
     * figures and its audit trail, but stops existing for everything that adds
     * up — the totals, the PDF and every calculator, all of which go through
     * repository reads that exclude archived rows. The screen alone still shows
     * it, struck through, so it can be put back
     * ({@link #restoreAdjustmentLine}). And because the row stays, the partial
     * unique index and the initialisation's existence check keep a re-run from
     * quietly recreating the line somebody decided to take off.
     */
    @Transactional
    public void archiveAdjustmentLine(Long id, Long adjustmentId) {
        PayrollRunItem item = payrollRunItemRepository.findByIdWithMonthlyReport(id)
                .orElseThrow(() -> new IllegalArgumentException("Stavka obračuna nije pronađena (id: " + id + ")."));
        requireOpenForThisCaller(item);

        PayrollAdjustment adj = lineToRemoveOrRestore(id, adjustmentId);
        if (adj.getArchivedAt() != null) {
            return; // already off this payroll — nothing left to decide
        }

        adj.setArchivedAt(OffsetDateTime.now());
        adj.setIsApplied(false);
        stampEdited(adj);
        payrollAdjustmentRepository.save(adj);

        markHumanDecision(id);
        recalculateSummaryTotals(item);
        item.setUpdatedAt(OffsetDateTime.now());
        payrollRunItemRepository.save(item);
        propagateToNextMonthItem(item);
    }

    /**
     * Put a removed line back — always possible while the payroll is open, and
     * for exactly the people who may remove it.
     *
     * <p>A line the system calculates comes back at what it is worth NOW: no
     * calculator could reach it while it was off, so the shifts worked and the
     * prices changed since are caught up on here. A figure somebody typed
     * survives, by the same rules every recalculation follows, and a hand-made
     * line returns exactly as it left.
     */
    @Transactional
    public void restoreAdjustmentLine(Long id, Long adjustmentId) {
        PayrollRunItem item = payrollRunItemRepository.findByIdWithMonthlyReport(id)
                .orElseThrow(() -> new IllegalArgumentException("Stavka obračuna nije pronađena (id: " + id + ")."));
        requireOpenForThisCaller(item);

        PayrollAdjustment adj = lineToRemoveOrRestore(id, adjustmentId);
        if (adj.getArchivedAt() == null) {
            return; // on this payroll already
        }
        PayrollSchemeScope scope = scopeFor(item);
        if (!scope.allowsAdjustmentCategory(adj.getPayrollAdjustmentCategory().getId())) {
            throw new ConflictException(
                    "Ova stavka obračuna nije predviđena za način obračuna ovog zaposlenog.");
        }

        adj.setArchivedAt(null);
        adj.setIsApplied(true);
        catchUpPreviousPhone(item, adj);
        stampEdited(adj);
        payrollAdjustmentRepository.save(adj);

        markHumanDecision(id);
        if (!Boolean.TRUE.equals(adj.getIsCustom()) && item.getMonthlyReport() != null) {
            item = recalculateFromMonthlyReport(item, item.getMonthlyReport(), scope);
        } else {
            recalculateSummaryTotals(item);
            item.setUpdatedAt(OffsetDateTime.now());
            payrollRunItemRepository.save(item);
        }
        propagateToNextMonthItem(item);
    }

    /** The line both doors act on, after the questions both of them ask. */
    private PayrollAdjustment lineToRemoveOrRestore(Long id, Long adjustmentId) {
        PayrollAdjustment adj = payrollAdjustmentRepository.findByIdWithCategory(adjustmentId)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Korekcija obračuna nije pronađena (id: " + adjustmentId + ")."));
        if (!adj.getPayrollRunItem().getId().equals(id)) {
            throw new IllegalArgumentException(
                    "Korekcija obračuna (id: " + adjustmentId + ") ne pripada stavci obračuna (id: " + id + ").");
        }
        if (payrollVisibilityPolicy.isRestrictedUser()
                && !fieldAccessService.accessTo(adj.getPayrollAdjustmentCategory().getCode()).canEdit()) {
            throw new ConflictException("Nemate pravo da menjate stavku "
                    + adj.getPayrollAdjustmentCategory().getCode() + " na obračunu.");
        }
        return adj;
    }

    private void stampEdited(PayrollAdjustment adj) {
        Long userId = currentUserService.getCurrentUserId();
        if (userId != null) {
            adj.setEditedBy(referenceProvider.getRequiredReference(
                    com.aleksandarparipovic.marel_app.user.User.class, userId, "editedBy"));
        }
        adj.setEditedAt(OffsetDateTime.now());
        adj.setUpdatedAt(OffsetDateTime.now());
    }

    /**
     * Last month's phone is not calculated here — the previous month pushes it
     * across ({@link #propagateToNextMonthItem}), and that push finds nothing
     * while the line is off. So a returning line asks for it. A figure somebody
     * typed is left alone.
     */
    private void catchUpPreviousPhone(PayrollRunItem item, PayrollAdjustment adj) {
        if (!"PHONE_PREVIOUS_MONTH".equals(adj.getPayrollAdjustmentCategory().getCode())
                || item.getPeriod() == null || item.getEmployee() == null
                || differsFromSystem(adj.getAmount(), adj.getSystemAmount())) {
            return;
        }
        payrollRunItemRepository.findByEmployee_IdAndPeriod(
                        item.getEmployee().getId(), item.getPeriod().minusMonths(1).withDayOfMonth(1))
                .stream().findFirst()
                .flatMap(prev -> payrollAdjustmentRepository
                        .findByItemIdAndCategoryCode(prev.getId(), CAT_CODE_PHONE_CURRENT_MONTH))
                .ifPresent(phone -> {
                    adj.setAmount(orZero(phone.getAmount()));
                    adj.setSystemAmount(orZero(phone.getAmount()));
                });
    }

    /** The guards patch() opens with, for the other doors that move money. */
    private void requireOpenForThisCaller(PayrollRunItem item) {
        if (STATUS_LOCKED.equals(item.getStatus())) {
            throw new ConflictException("Obračun je zaključan i više se ne menja.");
        }
        refuseIfClosedForCaller(item);
    }

    /**
     * Who may write at which step of the chain. DRAFT is open to the supervisor
     * and to the director alike; APPROVED is closed to both until it is returned
     * to DRAFT; SENT is payroll's alone.
     */
    private void refuseIfClosedForCaller(PayrollRunItem item) {
        String status = item.getStatus();
        if (STATUS_APPROVED.equals(status) && payrollVisibilityPolicy.mustReopenApproved()) {
            throw new ConflictException(
                    "Obračun je odobren i više se ne menja. Vratite ga na doradu da biste ga menjali.");
        }
        if (STATUS_SENT.equals(status) && payrollVisibilityPolicy.isRestrictedUser()) {
            throw new ConflictException(
                    "Obračun je predat obračunskoj službi. Za izmenu podnesite zahtev.");
        }
    }

    /**
     * Populates {@link PayrollRunItemCategory} rows from the corresponding
     * {@link MonthlyReportCategory} rows for the same monthly report.
     * Matches by {@code workCodeCategory.id}.
     *
     * <p>For each matched category:
     * <ul>
     *   <li>Copies time/quantity totals from the monthly report category.</li>
     *   <li>Snapshots {@code isPaid}, {@code normMultiplier} from {@link com.aleksandarparipovic.marel_app.work_code.WorkCodeCategory}.</li>
     *   <li>Sets {@code effectiveMinutes = totalWeightedNormMinutes} (pre-weighted by the daily recalc).</li>
     *   <li>Recalculates {@code amount = (effectiveMinutes / 60) * hourlyRate}.</li>
     *   <li>Recalculates {@code bonusAmount} using the item's {@code performanceCoefficient}
     *       if the category is paid.</li>
     * </ul>
     */
    private void populateItemCategoriesFromMonthlyReport(PayrollRunItem item, MonthlyReport mr,
                                                        PayrollSchemeScope scope) {
        List<MonthlyReportCategory> monthlyCategories =
                monthlyReportCategoryRepository.findByMonthlyReportIdWithCategory(mr.getId());

        if (monthlyCategories.isEmpty()) return;

        /*
         * Keyed by CATEGORY AND COEFFICIENT, because a month can hold the same
         * category twice.
         *
         * <p>This used to be keyed on the category alone, with `(a, b) -> a` to
         * settle collisions — which was correct only while collisions were
         * impossible. Once a supervisor can type a coefficient over one operation,
         * four hours of J arrive as two hours at 1.10 and two at 1.20, and keeping
         * the first would have dropped the other two hours out of the payroll
         * entirely. Not a display fault: that is money the employee worked for and
         * would not have been paid.
         */
        java.util.Map<CategoryCoefficientKey, MonthlyReportCategory> byWcc = monthlyCategories.stream()
                .collect(java.util.stream.Collectors.toMap(
                        PayrollRunItemService::keyOf,
                        c -> c,
                        (a, b) -> a,
                        java.util.LinkedHashMap::new));

        List<PayrollRunItemCategory> itemCategories =
                new java.util.ArrayList<>(
                        payrollRunItemCategoryRepository.findByPayrollRunItemIdWithWorkCodeCategory(item.getId()));

        // A category the monthly report HAS but the item does not gets a row
        // created for it now.
        //
        // Without this, those minutes are silently dropped from payroll: the loop
        // below walks the item's existing rows and matches the monthly report to
        // them, so anything with no row simply never appears. It happens whenever
        // the set of categories changes after a run was initialised — a new
        // category, or an employee moved onto a scheme whose work lands on a
        // category their payroll item was never given a row for.
        //
        // Created regardless of what the scheme allows: this row exists because
        // the work is REAL and already recorded. Refusing it here would lose
        // money to make a display rule tidy.
        java.util.Set<CategoryCoefficientKey> existingKeys = itemCategories.stream()
                .map(PayrollRunItemService::keyOf)
                .collect(java.util.stream.Collectors.toCollection(java.util.LinkedHashSet::new));

        for (java.util.Map.Entry<CategoryCoefficientKey, MonthlyReportCategory> entry : byWcc.entrySet()) {
            if (existingKeys.contains(entry.getKey())) {
                continue;
            }
            MonthlyReportCategory mrc = entry.getValue();
            PayrollRunItemCategory created = newItemCategory(item, mrc.getWorkCodeCategory());
            // Stamped before the row is keyed, or the pair it was created FOR would
            // not be the pair it answers to a line below.
            created.setCategoryCoefficientSnapshot(entry.getKey().coefficient());
            created = payrollRunItemCategoryRepository.save(created);
            itemCategories.add(created);
            existingKeys.add(entry.getKey());
            log.info("PayrollRunItem {}: added missing category row for {} at coefficient {}"
                            + " — the monthly report has activity there",
                    item.getId(), mrc.getWorkCodeCategory().getCategoryNo(), entry.getKey().coefficient());
        }

        BigDecimal hourlyRate = item.getHourlyRate() != null ? item.getHourlyRate() : BigDecimal.ZERO;
        // The bonus rides the APPROVED (capped) coefficient, never the raw one.
        // The base amount below is already built from approved-weighted minutes and
        // the payslip shows the approved rate; paying the bonus on the uncapped
        // performance_coefficient let it climb past max_efficiency_percent while the
        // page said otherwise (most visibly on parallel work). Read from the monthly
        // report so it is the same figure the header shows, fresh regardless of
        // whether the item's own columns were just repopulated. Stored onto each
        // category below, so the hourly-rate recalc path reuses the capped value too.
        BigDecimal performanceCoeff = mr.getApprovedPerformanceCoefficient() != null
                ? mr.getApprovedPerformanceCoefficient() : BigDecimal.ZERO;
        OffsetDateTime now = OffsetDateTime.now();

        for (PayrollRunItemCategory cat : itemCategories) {
            MonthlyReportCategory mrc = byWcc.get(keyOf(cat));

            if (mrc == null) {
                // No activity for this category AT THIS COEFFICIENT this month —
                // zero it out. A row can arrive here because the category went
                // quiet, or because the coefficient its work was recorded at has
                // since changed; either way the minutes are somewhere else now and
                // leaving old figures on this row would double-count them.
                cat.setTotalMinutes(0);
                cat.setTotalPaidMinutes(0);
                cat.setTotalQuantity(0);
                cat.setTotalScrap(0);
                cat.setWeightedNormMinutes(BigDecimal.ZERO);
                cat.setEffectiveMinutes(BigDecimal.ZERO);
                cat.setAmount(BigDecimal.ZERO);
                cat.setBonusAmount(BigDecimal.ZERO);
                // THE RATE FOLLOWS THE ITEM HERE TOO. It used to be the one field
                // this branch left alone, so a row kept whatever rate it was last
                // written with: 0 for rows created while the item had no rate, and
                // an old figure for rows that once had activity. The payroll then
                // showed 500 at the top and 380 beside a category, which reads as
                // a fault rather than as the leftover it was. No money moves —
                // the amount is zero on both sides of this line.
                cat.setHourlyRate(categoryRate(cat, hourlyRate));
                cat.setUpdatedAt(now);
                continue;
            }

            // ── Copy totals ───────────────────────────────────────────────────
            cat.setTotalMinutes(mrc.getTotalMinutes());
            cat.setTotalPaidMinutes(mrc.getTotalPaidMinutes());
            cat.setTotalQuantity(mrc.getTotalQuantity());
            cat.setTotalScrap(mrc.getTotalScrap());
            cat.setWeightedNormMinutes(mrc.getTotalWeightedNormMinutes() != null
                    ? mrc.getTotalWeightedNormMinutes() : BigDecimal.ZERO);
            cat.setSourceType(mrc.getSourceType());

            // ── Snapshots from WorkCodeCategory ───────────────────────────────
            var wcc = cat.getWorkCodeCategory();
            cat.setCategoryIsPaidSnapshot(wcc.getIsPaid());
            cat.setCategoryAffectsNormSnapshot(wcc.getNormMultiplier() != null && wcc.getNormMultiplier() > 0);
            // The coefficient THIS ROW was recorded at, not whatever the category
            // says today. A supervisor may have typed one over on the operation,
            // and two rows of the same category may carry two different numbers —
            // reading the category here would price both of them wrong and would
            // silently re-price every closed month an administrator edits.
            cat.setCategoryCoefficientSnapshot(mrc.getNormMultiplier() != null
                    ? mrc.getNormMultiplier()
                    : (wcc.getNormMultiplier() != null
                            ? BigDecimal.valueOf(wcc.getNormMultiplier()) : BigDecimal.ONE));
            // What this category is worth when nobody has typed anything. Equal to
            // the above on every ordinary row; the payslip uses it to fold a
            // category's rows back into one line.
            cat.setCategoryDefaultCoefficientSnapshot(mrc.getNormMultiplierDefault() != null
                    ? mrc.getNormMultiplierDefault()
                    : cat.getCategoryCoefficientSnapshot());

            // ── effectiveMinutes = weighted norm minutes (already weighted by daily recalc) ──
            BigDecimal effectiveMinutes = cat.getWeightedNormMinutes().multiply(cat.getCategoryCoefficientSnapshot());
            cat.setEffectiveMinutes(effectiveMinutes);

            // ── Effective hourly rate for this category ───────────────────────
            BigDecimal categoryHourlyRate = categoryRate(cat, hourlyRate);
            cat.setHourlyRate(categoryHourlyRate);

            // ── amount = (effectiveMinutes / 60) * categoryHourlyRate ─────────
            BigDecimal amount = effectiveMinutes
                    .divide(BigDecimal.valueOf(60), 10, RoundingMode.HALF_UP)
                    .multiply(categoryHourlyRate)
                    .setScale(2, RoundingMode.HALF_UP);
            cat.setAmount(amount);

            // ── bonusAmount = amount * performanceCoefficient (if paid) ───────
            //
            // A scheme with allows_performance_bonus = false pays no bonus at
            // all. Efficiency is NOT switched off by this: approved performance
            // already weighted the minutes that became weightedNormMinutes and
            // therefore the amount above. Only the bonus on top is removed.
            boolean bonusAllowed = scope == null || scope.allowsPerformanceBonus();
            if (bonusAllowed && Boolean.TRUE.equals(wcc.getIsPaid())
                    && performanceCoeff.compareTo(BigDecimal.ZERO) > 0) {
                cat.setCategoryAffectsBonusSnapshot(true);
                cat.setBonusAmount(amount.multiply(performanceCoeff).setScale(2, RoundingMode.HALF_UP));
            } else {
                cat.setCategoryAffectsBonusSnapshot(false);
                cat.setBonusAmount(BigDecimal.ZERO);
            }

            cat.setPerformanceCoefficient(performanceCoeff);
            cat.setUpdatedAt(now);
        }

        /*
         * LINES THAT ONLY EVER EXISTED BECAUSE SOMEBODY TYPED A NUMBER.
         *
         * Swept AFTER the figures are written rather than while they are, because
         * a line empties in two different ways and only the finished row shows
         * both: the month may no longer hold that coefficient at all (the override
         * was withdrawn, changed again, or the operation moved), or it may still
         * hold it with nothing on it. Deciding from the monthly rows alone caught
         * the first and left the second sitting on the payroll as "J, 1.20, 0:00"
         * — which reads as a fault rather than as the leftover it is.
         *
         * A line at the category's OWN coefficient is kept even at zero: "this
         * category, nothing this month" is an answer somebody may be looking for.
         *
         * Safe to delete: a LOCKED item never reaches this method at all
         * (loadForPayrollAccess returns early), so no frozen payroll can lose a
         * line, and these rows carry no human input of their own.
         */
        List<PayrollRunItemCategory> spentOverrideRows = itemCategories.stream()
                .filter(PayrollRunItemService::isSpentOverrideRow)
                .toList();

        if (!spentOverrideRows.isEmpty()) {
            itemCategories.removeAll(spentOverrideRows);
        }

        payrollRunItemCategoryRepository.saveAll(itemCategories);

        if (!spentOverrideRows.isEmpty()) {
            payrollRunItemCategoryRepository.deleteAll(spentOverrideRows);
            log.info("PayrollRunItem {}: removed {} empty override line(s)", item.getId(),
                    spentOverrideRows.size());
        }
    }

    /**
     * A line at a coefficient somebody typed, with nothing left on it.
     *
     * <p>Both halves matter. It must be an OVERRIDE — a coefficient the category
     * itself does not carry — because a line at the category's own coefficient is
     * meaningful when empty. And it must be EMPTY: no norm hours and no minutes.
     *
     * <p>Both, not either. A line with minutes but no norm hours is not unused —
     * it is work that measured at nothing, and deleting it would hide time
     * somebody was present for.
     *
     * <p>A row with no default recorded predates the column and is never treated
     * as an override: nothing is known about what it departed from, and guessing
     * would delete a line on a hunch.
     */
    private static boolean isSpentOverrideRow(PayrollRunItemCategory cat) {
        BigDecimal ownCoefficient = cat.getCategoryDefaultCoefficientSnapshot();
        if (ownCoefficient == null) {
            return false;
        }
        boolean overridden = coefficientKey(cat.getCategoryCoefficientSnapshot())
                .compareTo(coefficientKey(ownCoefficient)) != 0;
        if (!overridden) {
            return false;
        }
        BigDecimal normMinutes = cat.getWeightedNormMinutes();
        return (normMinutes == null || normMinutes.compareTo(BigDecimal.ZERO) == 0)
                && safe(cat.getTotalMinutes()) == 0;
    }

    /**
     * Recalculates hourlyRate, amount, and bonusAmount for all categories of the given item.
     * Formula: amount = (effectiveMinutes / 60) * hourlyRate
     *          bonusAmount = amount * performanceCoefficient  (only if categoryAffectsBonusSnapshot)
     */
    /**
     * Writes the rate the month is calculated at, from the three inputs it is
     * derived from.
     *
     * <p><b>The only place hourly_rate is assigned.</b> Everything else sets one
     * of the inputs — the typed rate, the system rate, or whether the mark is in
     * force — and calls this. That is what keeps "typed 500" and "500 because a
     * mark of 1.1 was applied to 454.55" from ever being written into the same
     * field and becoming indistinguishable.
     *
     * <p>Deliberately does NOT touch the category rows. The patch paths call
     * {@link #recalculateCategoriesForHourlyRate} straight after; the
     * recalculation path rewrites every category from the monthly report further
     * down, and doing it here as well would compute the same rows twice.
     */
    private void applyDerivedHourlyRate(PayrollRunItem item) {
        item.setHourlyRate(item.effectiveHourlyRate());
        // "A person typed this rate" — NOT "this rate differs from the system's",
        // which is a different question the moment a mark is applied.
        item.setHourlyRateOverridden(item.getHourlyRateManual() != null);
    }

    /**
     * Takes the mark out of force, keeping the mark itself.
     *
     * <p>Keeping it is the point: a mark that was withdrawn because somebody
     * typed a rate is still the mark that supervisor gave, and having to give it
     * again would lose both the value and who decided it. Only its EFFECT is
     * undone.
     */
    private void clearAppliedMark(PayrollRunItem item) {
        item.setPerformanceMarkApplied(false);
        item.setPerformanceMarkAppliedBy(null);
        item.setPerformanceMarkAppliedAt(null);
    }

    private void recalculateCategoriesForHourlyRate(Long itemId, BigDecimal newHourlyRate) {
        List<PayrollRunItemCategory> categories =
                payrollRunItemCategoryRepository.findByPayrollRunItemIdWithWorkCodeCategory(itemId);
        OffsetDateTime now = OffsetDateTime.now();
        for (PayrollRunItemCategory cat : categories) {
            var wcc = cat.getWorkCodeCategory();
            if (Boolean.TRUE.equals(wcc.getFixedHourlyRate())) {
                continue;
            }
            cat.setHourlyRate(newHourlyRate);
            BigDecimal effectiveMinutes = cat.getEffectiveMinutes() != null ? cat.getEffectiveMinutes() : BigDecimal.ZERO;
            BigDecimal amount = effectiveMinutes
                    .divide(BigDecimal.valueOf(60), 10, RoundingMode.HALF_UP)
                    .multiply(newHourlyRate)
                    .setScale(2, RoundingMode.HALF_UP);
            cat.setAmount(amount);

            if (Boolean.TRUE.equals(cat.getCategoryAffectsBonusSnapshot()) && cat.getPerformanceCoefficient() != null) {
                BigDecimal bonusAmount = amount.multiply(cat.getPerformanceCoefficient())
                        .setScale(2, RoundingMode.HALF_UP);
                cat.setBonusAmount(bonusAmount);
            } else {
                cat.setBonusAmount(BigDecimal.ZERO);
            }
            cat.setUpdatedAt(now);
        }
        payrollRunItemCategoryRepository.saveAll(categories);
    }

    /**
     * Apply one patch entry, refusing anything the scheme does not permit.
     *
     * <p>Three different edits, kept apart because they mean different things:
     *
     * <ul>
     *   <li>an INPUT edit — the unit price, the quantity, or a correction. The
     *       formula still runs, and the line is not overridden.</li>
     *   <li>a TOTAL override — the amount is typed in and the formula bypassed.
     *       Needs {@code allowTotalOverride} AND a reason.</li>
     *   <li>clearing an override — back to the system figure.</li>
     * </ul>
     *
     * <p>A line the scheme forces to zero refuses all three: a commercial bonus is
     * shown at 0,00 and there is no route, through any client, to put a number in it.
     */
    /**
     * Record that a PERSON did this, on the operations where one did.
     *
     * <p>This replaces trg_payroll_run_items_track_activity, which fired on every
     * update of the row. Recalculation is lazy — opening a payroll recomputes a
     * stale item inside the reader's own request, with their user id in the
     * session — so the trigger reported "user X edited this" for every payroll
     * that user merely opened after a rule change. Only the caller knows the
     * difference, so only the caller says.
     *
     * <p>Silent when nobody is logged in: a background sweep is not activity.
     */
    /**
     * Say, for the rest of this transaction, that what follows is somebody's
     * decision — and record it as this item's last activity.
     *
     * <p>TWO THINGS, ONE PLACE, because they answer the same question and were
     * always going to be called together. It is called from exactly three
     * methods: patch, lock and unlock. Reading a payroll — even when that read
     * recalculates — calls neither.
     *
     * <p>THE SESSION FLAG IS WHAT THE AUDIT TRIGGER WATCHES.
     * trg_audit_logs_payroll_adjustments used to fire on every write, so every
     * recalculation left a full-row diff per line: 20 954 of 33 472 entries in
     * the development database touched nothing but system_*, calculated_at and
     * calculation_inputs, against roughly thirty real decisions. And since a read
     * of a stale item is a write, the count grew whenever anybody opened a
     * payroll. Thirty decisions in thirty thousand entries is not a trail.
     *
     * <p>IT CANNOT BE A WHEN CLAUSE OVER COLUMNS, for the reason 2026-09-03-01
     * gives about activity: a patch and the recalculation it triggers land in the
     * SAME update on the same row, so no column test separates them. What DOES
     * separate them is which method was called, and only the caller knows that.
     * So the caller says so.
     *
     * <p>SET UNCONDITIONALLY, before the user check. A patch made with no
     * authenticated user — a test, a script — is still somebody's decision, and
     * an audit trail that quietly switches off when nobody is logged in is worse
     * than none.
     *
     * <p>{@code true} as the third argument makes it local to the transaction, so
     * it cannot leak into the next thing this connection does from the pool.
     */
    private void markHumanDecision(Long payrollRunItemId) {
        entityManager.createNativeQuery("SELECT set_config('app.records_decision', 'true', true)")
                .getSingleResult();

        Long userId = currentUserService.getCurrentUserId();
        if (userId == null || payrollRunItemId == null) {
            return;
        }
        payrollRunItemUpdateService.upsertActivity(payrollRunItemId, userId);
    }

    /**
     * Refuse any edit to a category the employee's scheme excludes — from EITHER
     * patch route, in one place.
     *
     * <p>THE REASON THIS IS ONE METHOD. The check first went into
     * applyAdjustmentPatch, which handles the {@code adjustments} array. The
     * parameters panel does not use that route: it sends baseBonusAmount and
     * bonusCorrectionAmount as ITEM fields, which land in their own branches
     * below. So a bonus was still accepted for an employee whose scheme forbids
     * it — the same defect, reported a second time, because the fix covered one of
     * two doors.
     *
     * <p>Everything that can put money on one of these three lines now passes
     * through here first. A new field on the request cannot quietly reopen it
     * without being added to this list.
     */
    /**
     * Refuse money edits from a caller who may not see money.
     *
     * <p>Refused LOUDLY rather than ignored: a supervisor who types an hourly
     * rate and gets a silent success believes it was saved. The same rule the
     * employee number follows.
     *
     * <p>The list is the item-level money fields the patch accepts. It is short
     * because almost everything else is edited on its own adjustment line, and
     * those lines are governed by the visibility of their category — which is
     * the configurable layer still to come.
     */
    private void refuseHiddenMoneyEdits(PayrollRunItemPatchRequest req) {
        if (!payrollVisibilityPolicy.isRestrictedUser()) {
            return;
        }
        if (req.isHourlyRatePresent()
                && !fieldAccessService.accessTo(PayrollFieldAccessService.FIELD_HOURLY_RATE).canEdit()) {
            throw new ConflictException(
                    "Nemate pravo da menjate satnicu na obračunu.");
        }
        // The total is patchable from the item, so refusing it on the lines is
        // not enough — this door was open while the other was being watched.
        if (req.getTotalNetEarnings() != null
                && !fieldAccessService.accessTo(PayrollFieldAccessService.FIELD_TOTAL_NET_EARNINGS).canEdit()) {
            throw new ConflictException(
                    "Nemate pravo da menjate ukupnu zaradu na obračunu.");
        }
    }

    /**
     * Refuse a change to a line this reader may see but not change.
     *
     * <p>The third and last of the write rules. The other two need no
     * configuration: what somebody cannot see they cannot write, and a payroll
     * that has been handed over is closed. This one is the remainder — the
     * hourly rate a supervisor must READ to make sense of the month and must not
     * touch — and it is the only one that has to be told, per line and per role,
     * from the settings screen.
     *
     * <p>Refused LOUDLY. The screen already arrives with these lines locked, so
     * reaching here means somebody went around it, and a silent success would be
     * the worst of the three answers.
     */
    private void refuseUneditableLine(PayrollAdjustment adj, AdjustmentPatchDto patch) {
        if (!payrollVisibilityPolicy.isRestrictedUser() || !changesTheLine(patch)) {
            return;
        }
        String code = adj.getPayrollAdjustmentCategory().getCode();
        if (!fieldAccessService.accessTo(code).canEdit()) {
            throw new ConflictException(
                    "Nemate pravo da menjate stavku " + code + " na obračunu.");
        }
    }

    private void refuseEditsToExcludedCategories(PayrollRunItem item, PayrollRunItemPatchRequest req) {
        // Nothing left: meal, transport and the bonus are all edited on their
        // lines, and applyAdjustmentPatch refuses a category the scheme excludes
        // for every one of them. Kept as the place that answer belongs, so a new
        // item-level money field cannot quietly reopen the hole this closed.
    }

    private void applyAdjustmentPatch(PayrollAdjustment adj, AdjustmentPatchDto patch,
                                      EffectiveComponentConfig config) {
        String code = adj.getPayrollAdjustmentCategory().getCode();

        if (config == null) {
            throw new IncompletePayrollConfigurationException(
                    "Stavka " + code + " nema pravilo za način obračuna ovog zaposlenog.");
        }
        // A CATEGORY THE SCHEME EXCLUDES IS NOT EDITABLE. This was never checked:
        // config == null and isForcedZero were, config.allowed() was not. A bonus
        // was entered for an employee whose scheme forbids the category, the patch
        // re-applied the line, and 8.000 went into total_net_earnings — until the
        // next recalculation quietly took it out again. Found by verifying a real
        // month, not by a test.
        if (!config.allowed() && touchesAValue(patch)) {
            throw new ConflictException(
                    "Stavka " + code + " ne pripada ovom zaposlenom po njegovom načinu obračuna.");
        }
        if (config.isForcedZero() && touchesAValue(patch)) {
            throw new ConflictException(
                    "Stavka " + code + " se po ovom načinu obračuna ne unosi i uvek je nula.");
        }

        if (Boolean.TRUE.equals(patch.getClearOverride())) {
            adj.setAmount(adj.getSystemAmount());
            adj.setIsOverridden(false);
            adj.setOverrideReason(null);
        }

        if (patch.getQuantity() != null) {
            requireEditableInput(config, "QUANTITY", code);
            adj.setQuantity(patch.getQuantity().setScale(4, RoundingMode.HALF_UP));
            adj.setHasManualInput(true);
        }
        if (patch.getUnitAmount() != null) {
            requireEditableInput(config, "UNIT_AMOUNT", code);
            adj.setUnitAmount(patch.getUnitAmount().setScale(4, RoundingMode.HALF_UP));
            adj.setHasManualInput(true);
        }
        if (patch.getBaseAmount() != null) {
            // Only where a correction is what the scheme lets a person edit — that
            // is the shape this exists for, and permitting it everywhere would be a
            // second route to a total on lines that allow no such thing.
            requireEditableInput(config, "CORRECTION", code);
            adj.setAmount(patch.getBaseAmount()
                    .add(orZero(adj.getCorrectionAmount()))
                    .setScale(2, RoundingMode.HALF_UP));
            adj.setHasManualInput(true);
        }
        if (patch.getCorrectionAmount() != null) {
            requireEditableInput(config, "CORRECTION", code);
            // The base is amount minus the OLD correction; keep it and put the new
            // correction on top, or changing the tier would silently move the base.
            BigDecimal keptBase = orZero(adj.getAmount()).subtract(orZero(adj.getCorrectionAmount()));
            adj.setCorrectionAmount(patch.getCorrectionAmount().setScale(2, RoundingMode.HALF_UP));
            adj.setAmount(keptBase.add(adj.getCorrectionAmount()).setScale(2, RoundingMode.HALF_UP));
            adj.setHasManualInput(true);
        }

        if (patch.getAmount() != null) {
            BigDecimal amount = patch.getAmount().setScale(2, RoundingMode.HALF_UP);

            // THE ORDER HERE MATTERS, and getting it wrong made every manual line
            // uneditable. A MANUAL category has no calculator, so its system_amount
            // stays 0 — and comparing against 0 said that typing 5.000 into
            // PAID_PART_2 "bypassed the formula" and demanded allow_total_override.
            // There is no formula to bypass. When the scheme names AMOUNT as the
            // editable input, the amount IS the input.
            boolean amountIsTheInput = "AMOUNT".equals(config.editableInput());
            boolean differsFromSystem = adj.getSystemAmount() != null
                    && amount.compareTo(adj.getSystemAmount()) != 0;

            if (amountIsTheInput) {
                // Nothing to check beyond the policy already allowing it.
            } else if (differsFromSystem) {
                // A figure the calculation did not produce. Whether that is allowed
                // is the scheme's to say, and D7 requires a reason for it either way
                // — the audit trail records who and when, but only this says what
                // the decision was.
                if (!config.allowTotalOverride()) {
                    throw new ConflictException(
                            "Ukupan iznos stavke " + code + " se ne može uneti ručno.");
                }
                if (patch.getOverrideReason() == null || patch.getOverrideReason().isBlank()) {
                    throw new ConflictException(
                            "Razlog je obavezan kada se ručno unosi ukupan iznos stavke " + code + ".");
                }
                adj.setIsOverridden(true);
                adj.setOverrideReason(patch.getOverrideReason());
            } else if (!config.allowTotalOverride()) {
                // Not an amount-editable line, and the figure sent is the system's
                // own — a no-op. Accepted where a total override is permitted, so
                // that re-saving a form does not fail; refused otherwise.
                requireEditableInput(config, "AMOUNT", code);
            }

            adj.setAmount(amount);
            // Somebody has now answered for this line. Zero counts as an answer;
            // the flag is what separates it from silence.
            adj.setHasManualInput(true);
        }

        // AN INPUT EDIT MUST LEAVE THE LINE ADDING UP. Setting a unit price and
        // leaving `amount` at the old figure is what the item-column branch used to
        // recompute on the caller's behalf — with that branch gone, the line has to
        // apply its own formula, which is the one the recalculation uses:
        //
        //     amount = (quantity ?? system_quantity) × (unit_amount ?? system_unit_amount)
        //            + correction_amount
        //
        // Not when the total was typed in: then there is no formula to apply.
        if (patch.getAmount() == null
                && patch.getBaseAmount() == null && patch.getCorrectionAmount() == null
                && (patch.getQuantity() != null || patch.getUnitAmount() != null)
                && !Boolean.TRUE.equals(adj.getIsOverridden())) {
            BigDecimal qty = adj.getQuantity() != null ? adj.getQuantity() : adj.getSystemQuantity();
            BigDecimal unit = adj.getUnitAmount() != null ? adj.getUnitAmount() : adj.getSystemUnitAmount();
            if (qty != null && unit != null) {
                adj.setAmount(qty.multiply(unit)
                        .add(adj.getCorrectionAmount() != null ? adj.getCorrectionAmount() : BigDecimal.ZERO)
                        .setScale(2, RoundingMode.HALF_UP));
            }
        }

        if (patch.getIsApplied() != null) {
            adj.setIsApplied(patch.getIsApplied());
        }
        if (patch.getNote() != null) {
            adj.setNote(patch.getNote());
        }
        if (patch.getDisplayName() != null) {
            // Blank clears the typed name — the line goes back to showing its
            // category's name, translations included.
            String name = patch.getDisplayName().trim();
            if (name.length() > 120) {
                throw new ConflictException("Naziv stavke može imati najviše 120 znakova.");
            }
            adj.setDisplayName(name.isEmpty() ? null : name);
        }
    }

    /**
     * Does this patch put a figure on the line?
     *
     * <p>EVERY money-bearing field has to be listed. baseAmount was added and this
     * was not, so a bonus base sailed past the excluded-category check while a
     * total and a correction were both refused — the same defect the user reported
     * twice, reopened by a new field. The tests caught it; the review did not.
     */
    /**
     * Wider than {@link #touchesAValue}, deliberately.
     *
     * <p>Clearing an override puts the system amount back, and switching a line
     * off takes it out of the totals. Neither carries a number in the request and
     * both change what the employee is paid, so a rule about who may change a
     * line has to count them. A note does not.
     */
    private static boolean changesTheLine(AdjustmentPatchDto patch) {
        return touchesAValue(patch)
                || Boolean.TRUE.equals(patch.getClearOverride())
                || patch.getIsApplied() != null
                // A rename carries no number, but it rewrites what the payslip
                // SAYS a figure is — a line somebody may not edit keeps its name.
                || patch.getDisplayName() != null;
    }

    private static boolean touchesAValue(AdjustmentPatchDto patch) {
        return patch.getAmount() != null || patch.getQuantity() != null
                || patch.getUnitAmount() != null || patch.getCorrectionAmount() != null
                || patch.getBaseAmount() != null;
    }

    private void requireEditableInput(EffectiveComponentConfig config, String wanted, String code) {
        if (!wanted.equals(config.editableInput())) {
            throw new ConflictException(
                    "Stavka " + code + " ne dozvoljava izmenu ovog polja"
                            + ("NONE".equals(config.editableInput())
                                    ? "." : " — dozvoljeno je: " + config.editableInput() + "."));
        }
    }

    /**
     * The inputs one calculator run is allowed to see, resolved for the period.
     *
     * <p>Everything date-effective is read at {@code pricingDate}, so a calculator
     * cannot reach for {@code now()} even by accident. It is also the shape a
     * payroll run needs: the two lookups here are the ones phase 4 hoists out of
     * the loop and does once for the whole batch.
     */
    private ComponentContext componentContextFor(PayrollRunItem item, MonthlyReport mr,
                                                 LocalDate pricingDate) {
        Long employeeId = item.getEmployee() == null ? null : item.getEmployee().getId();

        Map<String, BigDecimal> employeeValues = employeeId == null
                ? Map.of()
                : employeePayrollValueService.numericValuesOn(List.of(employeeId), pricingDate)
                        .getOrDefault(employeeId, Map.of());

        // The BOOLEAN half of the same history: which modes this employee is on.
        java.util.Set<String> employeeFlags = employeeId == null
                ? java.util.Set.of()
                : employeePayrollValueService.trueFlagsOn(List.of(employeeId), pricingDate)
                        .getOrDefault(employeeId, java.util.Set.of());

        // EVERYTHING IS READ AT THE MONTH'S FIRST DAY — the company prices and the
        // employee's own values alike. A payroll month is priced by what was true
        // when it started, so a price raised mid-month applies from the NEXT month.
        // Confirmed by the client on 2026-08-04, for both prices, after a day spent
        // trying the other rule.
        //
        // Never now(): reading these at today's date is what made recalculating
        // March in July charge July's prices.
        Map<String, BigDecimal> settings = new java.util.HashMap<>();
        settings.put(MealAllowanceCalculator.SETTING_MEAL_PER_DAY,
                appSettingService.getMealAllowancePerDayOn(pricingDate));
        settings.put(TransportAllowanceCalculator.SETTING_TRANSPORT_PER_DAY,
                appSettingService.getTransportAllowancePerDayOn(pricingDate));

        return new ComponentContext(item, mr, mr.getStartDate(), mr.getEndDate(),
                employeeValues, settings, employeeFlags);
    }

    /**
     * Write a calculated line onto its adjustment row.
     *
     * <p>Also records what the calculator was given. A line that comes out at zero
     * is common and legitimate — no rate configured, no qualifying shift, excluded
     * by the scheme — and without the reason none of those can be told apart from
     * a fault when somebody asks why a payslip changed.
     */




    /** Put a price a person set on the line, where the recalculation reads it. */
    private void recordHumanUnitAmount(Long itemId, String categoryCode, BigDecimal unitAmount) {
        payrollAdjustmentRepository.findByItemIdAndCategoryCode(itemId, categoryCode)
                .ifPresent(adj -> {
                    adj.setUnitAmount(unitAmount);
                    adj.setHasManualInput(true);
                    payrollAdjustmentRepository.save(adj);
                });
    }

    /**
     * Mark a line as carrying a figure a person entered.
     *
     * <p>has_manual_input, not is_overridden: this path has no reason to record and
     * chk_pa_override_reason refuses a flagged row without one. What is known is
     * that a person entered it, and that is what gets written.
     */
    private void recordHumanAmount(Long itemId, String categoryCode) {
        payrollAdjustmentRepository.findByItemIdAndCategoryCode(itemId, categoryCode)
                .ifPresent(adj -> {
                    adj.setHasManualInput(true);
                    payrollAdjustmentRepository.save(adj);
                });
    }

    /**
     * Whether a figure on the line is a person's rather than the calculation's.
     *
     * <p>STEP 2 READS THIS INSTEAD OF payroll_run_items.*_overridden. The five
     * flags on the item said the same thing about three lines, in columns nothing
     * else could reach; the line has always been where the figure itself lives.
     *
     * <p>The test is a comparison, not a flag, because the line has one
     * has_manual_input for a row that can carry two independently editable parts —
     * the bonus base and its tier. Comparing each part against what the rules
     * produced answers per part.
     *
     * <p>The one case it gets "wrong" is somebody typing exactly the figure the
     * system produced. The recalculation then overwrites it with the same number,
     * which changes nothing and is why this is safe here — unlike inferring
     * is_overridden the same way, which mislabelled ordinary recalculations as
     * human decisions and is what 2026-08-12-01 had to undo.
     */
    /**
     * A line whose figure is the employee's, not this month's.
     *
     * <p>The value in force for THIS month becomes the line's system amount, so a
     * fixed salary agreed once applies every month by itself. A figure somebody
     * typed on the payroll wins and is left exactly as it is — the same rule the
     * meal price follows, and the reason a person's decision is never overwritten
     * by a sweep.
     *
     * <p>WITH NO VALUE CONFIGURED THE LINE IS NOT TOUCHED. That is what makes
     * introducing this rule safe on months already calculated: an employee who has
     * no value keeps whatever the line says, so nobody's phone charge is quietly
     * zeroed by the arrival of a rule.
     */
    private void applyEmployeeValueToLine(PayrollRunItem item, LocalDate pricingDate,
                                          String categoryCode, String valueCode) {
        if (item.getEmployee() == null || pricingDate == null) {
            return;
        }
        Optional<BigDecimal> configured = employeePayrollValueService.numericValueOn(
                item.getEmployee().getId(), valueCode, pricingDate);
        if (configured.isEmpty()) {
            return;
        }
        BigDecimal system = configured.get().setScale(2, RoundingMode.HALF_UP);

        payrollAdjustmentRepository.findByItemIdAndCategoryCode(item.getId(), categoryCode)
                .ifPresent(line -> {
                    // Asked against the PREVIOUS system figure, before it is
                    // replaced: that is the only thing that says whether the
                    // amount on the line was following the calculation or was
                    // somebody's own.
                    boolean human = differsFromSystem(line.getAmount(), line.getSystemAmount());

                    line.setSystemAmount(system);
                    if (!human) {
                        line.setAmount(system);
                    }
                    line.setCalculatedAt(OffsetDateTime.now());
                    line.setUpdatedAt(OffsetDateTime.now());
                    payrollAdjustmentRepository.save(line);
                });
    }

    private static boolean differsFromSystem(BigDecimal effective, BigDecimal system) {
        if (effective == null) {
            return false;
        }
        return effective.compareTo(system != null ? system : BigDecimal.ZERO) != 0;
    }

    private static BigDecimal orZero(BigDecimal value) {
        return value != null ? value : BigDecimal.ZERO;
    }

    /** The three calculated lines of an item, by category code. */
    private Map<String, PayrollAdjustment> calculatedLines(Long itemId) {
        return payrollAdjustmentRepository.findByPayrollRunItemIdWithCategory(itemId).stream()
                .collect(java.util.stream.Collectors.toMap(
                        a -> a.getPayrollAdjustmentCategory().getCode(), a -> a, (a, b) -> a));
    }

    /**
     * Drop an override flag that carries no reason, when the calculation is about
     * to write over the amount anyway.
     *
     * <p>{@code chk_pa_override_reason} arrived NOT VALID (2026-08-25-01) so that
     * overrides recorded before the rule existed were not given invented
     * explanations. NOT VALID exempts existing rows from the initial check — it
     * does NOT exempt them from being checked when something UPDATES them. So the
     * 24 rows in that state sat quietly until a recalculation touched one, and
     * then the whole recalculation failed: 12 payroll items could not be
     * recalculated at all.
     *
     * <p>Clearing the flag here states what becomes true in the same write: the
     * row now holds the figure the calculation produced, so it is not somebody's
     * typed-in total any more. The alternative — writing "migrated" into a field
     * meant for a person's explanation — would put words in their mouth, which is
     * exactly what the NOT VALID was avoiding.
     *
     * <p>An override WITH a reason is left untouched. This only reaches rows the
     * old rule allowed to exist.
     */
    private static void clearUnreasonedOverride(PayrollAdjustment adjustment) {
        if (Boolean.TRUE.equals(adjustment.getIsOverridden())
                && (adjustment.getOverrideReason() == null
                    || adjustment.getOverrideReason().isBlank())) {
            adjustment.setIsOverridden(false);
        }
    }

    private void syncAdjustment(Long itemId, String categoryCode, BigDecimal amount,
                                ComponentResult result, boolean applied) {
        syncAdjustment(itemId, categoryCode, amount, result, applied, true);
    }

    /**
     * @param writeAmount false when a person's figure is being kept.
     *
     * <p>THE SYSTEM FIGURES ARE WRITTEN EITHER WAY. Skipping the whole sync when a
     * human value wins left the line's system_amount, system_quantity,
     * system_unit_amount, calculation_inputs and calculated_at frozen at whatever
     * the last automatic run produced — so the line could not say what the
     * calculation WOULD have paid, which is the entire point of keeping the system
     * values beside the effective ones. It also made those lines look never
     * calculated: two of them still read that way in the step-3 report after a
     * sweep that had in fact visited them.
     */
    private void syncAdjustment(Long itemId, String categoryCode, BigDecimal amount,
                                ComponentResult result, boolean applied, boolean writeAmount) {
        payrollAdjustmentRepository.findByItemIdAndCategoryCode(itemId, categoryCode)
                .ifPresent(adjustment -> {
                    if (writeAmount) {
                        clearUnreasonedOverride(adjustment);
                        adjustment.setAmount(amount);
                    }
                    adjustment.setSystemAmount(result.systemAmount());
                    adjustment.setSystemQuantity(result.systemQuantity());
                    adjustment.setSystemUnitAmount(result.systemUnitAmount());
                    adjustment.setIsApplied(applied);
                    adjustment.setCalculationInputs(result.inputs());
                    adjustment.setCalculatedAt(OffsetDateTime.now());
                    adjustment.setUpdatedAt(OffsetDateTime.now());
                    payrollAdjustmentRepository.save(adjustment);
                });
    }

    private static int intValue(BigDecimal value) {
        return value == null ? 0 : value.intValue();
    }

    /**
     * Finds an adjustment by category code and updates its amount and isApplied flag.
     * Used for categories where calculation_key is NULL (e.g. FIXED_SALARY).
     */
    private void updateAdjustmentByCategoryCode(Long itemId, String categoryCode, BigDecimal amount, boolean isApplied) {
        updateAdjustmentByCategoryCode(itemId, categoryCode, amount, isApplied, false);
    }

    /**
     * @param humanOverride whether this write is a person replacing the final
     *        amount, as opposed to the system writing what it computed.
     *
     * <p>The caller has to say which, because the value alone cannot. This method
     * used to infer it — {@code isOverridden = amount != systemAmount} — and got it
     * wrong in the common case: a recalculation writes the system's own figure and
     * was then marking the line as overridden by a human. It also could not tell a
     * repriced meal, which is an edit to an INPUT with the formula still running,
     * from a typed-in total, which bypasses the formula. D7 needs those apart.
     */
    private void updateAdjustmentByCategoryCode(Long itemId, String categoryCode, BigDecimal amount,
                                                boolean isApplied, boolean humanOverride) {
        payrollAdjustmentRepository.findByItemIdAndCategoryCode(itemId, categoryCode)
                .ifPresent(adj -> {
                    clearUnreasonedOverride(adj);
                    adj.setAmount(amount);
                    adj.setIsApplied(isApplied);
                    if (humanOverride) {
                        adj.setIsOverridden(
                                adj.getSystemAmount() != null
                                        && amount.compareTo(adj.getSystemAmount()) != 0);
                    }
                    adj.setUpdatedAt(OffsetDateTime.now());
                    payrollAdjustmentRepository.save(adj);
                });
    }

    /**
     * Take every adjustment the scheme excludes out of the arithmetic.
     *
     * <p>Not merely hidden: zeroed and un-applied, so it contributes nothing to
     * any sum. Every total in this class filters on {@code isApplied}, so this is
     * what makes "does not affect this employee" literally true rather than
     * cosmetically true.
     *
     * <p>Rows are neutralised rather than deleted. A run initialised before a
     * scheme change already has them, deleting is irreversible, and an
     * administrator who moves the employee back gets the line back with no data
     * lost.
     */
    private void neutraliseExcludedAdjustments(PayrollRunItem item, PayrollSchemeScope scope) {
        if (scope == null) {
            return;
        }
        List<PayrollAdjustment> adjustments =
                payrollAdjustmentRepository.findByPayrollRunItemIdWithCategory(item.getId());

        List<PayrollAdjustment> changed = new java.util.ArrayList<>();
        for (PayrollAdjustment adjustment : adjustments) {
            Long categoryId = adjustment.getPayrollAdjustmentCategory().getId();
            if (scope.allowsAdjustmentCategory(categoryId)) {
                continue;
            }
            boolean wasCounted = Boolean.TRUE.equals(adjustment.getIsApplied())
                    || (adjustment.getAmount() != null && adjustment.getAmount().compareTo(BigDecimal.ZERO) != 0);
            if (!wasCounted) {
                continue;
            }
            adjustment.setIsApplied(false);
            adjustment.setAmount(BigDecimal.ZERO);
            adjustment.setSystemAmount(BigDecimal.ZERO);
            adjustment.setUpdatedAt(OffsetDateTime.now());
            changed.add(adjustment);
        }

        if (!changed.isEmpty()) {
            payrollAdjustmentRepository.saveAll(changed);
            log.info("PayrollRunItem {}: {} adjustment line(s) excluded by the compensation scheme were zeroed",
                    item.getId(), changed.size());
        }
    }

    /**
     * An empty payroll category row.
     *
     * <p>Mirrors {@code PayrollRunInitializationTxService.buildItemCategory} —
     * the same shape, created at a different moment. Every value is filled in by
     * the population loop immediately afterwards; this only has to be valid
     * enough to insert.
     */
    /**
     * A category's own fixed rate when it has one, otherwise the payroll's.
     *
     * <p>One expression for both branches of the loop above — with a copy each,
     * the one covering categories with no activity is the one that gets
     * forgotten, which is exactly what happened.
     */
    private static BigDecimal categoryRate(PayrollRunItemCategory cat, BigDecimal itemRate) {
        var wcc = cat.getWorkCodeCategory();
        return Boolean.TRUE.equals(wcc.getFixedHourlyRate()) && wcc.getHourlyRate() != null
                ? wcc.getHourlyRate()
                : itemRate;
    }

    /**
     * What identifies one payroll line: a category AT ONE COEFFICIENT.
     *
     * <p>Two lines of the same category are not a mistake — they are the same work
     * priced differently, one of them because somebody decided so. The payslip
     * folds them back into one; the payroll itself keeps them apart, because that
     * is where the money is computed.
     */
    private record CategoryCoefficientKey(Long categoryId, BigDecimal coefficient) {}

    /**
     * Normalised so 1.1 and 1.10 are one key.
     *
     * <p>They arrive from different places — a report row is NUMERIC(38,2), a
     * category multiplier is a double — and BigDecimal equality, which is what a
     * map key uses, calls them different.
     */
    private static BigDecimal coefficientKey(BigDecimal coefficient) {
        return (coefficient == null ? BigDecimal.ONE : coefficient)
                .setScale(2, RoundingMode.HALF_UP);
    }

    private static CategoryCoefficientKey keyOf(MonthlyReportCategory mrc) {
        return new CategoryCoefficientKey(
                mrc.getWorkCodeCategory().getId(), coefficientKey(mrc.getNormMultiplier()));
    }

    private static CategoryCoefficientKey keyOf(PayrollRunItemCategory cat) {
        return new CategoryCoefficientKey(
                cat.getWorkCodeCategory().getId(), coefficientKey(cat.getCategoryCoefficientSnapshot()));
    }

    private PayrollRunItemCategory newItemCategory(PayrollRunItem item,
                                                   com.aleksandarparipovic.marel_app.work_code.WorkCodeCategory wcc) {
        PayrollRunItemCategory cat = new PayrollRunItemCategory();
        cat.setPayrollRunItem(item);
        cat.setWorkCodeCategory(wcc);
        cat.setSourceType(wcc.getType());
        cat.setTotalMinutes(0);
        cat.setTotalPaidMinutes(0);
        cat.setTotalQuantity(0);
        cat.setTotalScrap(0);
        cat.setWeightedNormMinutes(BigDecimal.ZERO);
        cat.setCategoryCoefficientSnapshot(wcc.getNormMultiplier() != null
                ? BigDecimal.valueOf(wcc.getNormMultiplier()) : BigDecimal.ONE);
        cat.setEffectiveMinutes(BigDecimal.ZERO);
        cat.setHourlyRate(Boolean.TRUE.equals(wcc.getFixedHourlyRate()) && wcc.getHourlyRate() != null
                ? wcc.getHourlyRate()
                : (item.getHourlyRate() != null ? item.getHourlyRate() : BigDecimal.ZERO));
        cat.setAmount(BigDecimal.ZERO);
        cat.setCategoryAffectsNormSnapshot("WORK".equals(wcc.getType()));
        cat.setCategoryAffectsBonusSnapshot("WORK".equals(wcc.getType()));
        cat.setCreatedAt(OffsetDateTime.now());
        return cat;
    }

    /**
     * Whether an adjustment category is available under this scope.
     *
     * <p>By code, because these three amounts are computed by name in this class
     * and there is no entity to hand at the point of the check. A null scope is
     * unrestricted.
     */
    private boolean allowsAdjustmentCode(PayrollSchemeScope scope, String code) {
        if (scope == null) {
            return true;
        }
        return payrollAdjustmentCategoryRepository.findByCode(code)
                .map(category -> scope.allowsAdjustmentCategory(category.getId()))
                .orElse(true);
    }

    /**
     * What this reader may DO to this payroll.
     *
     * <p>Answered by capability, not by a role name. It used to compare
     * authorities against {@code ROLE_ADMIN} while they are issued as
     * {@code ROLE_<lowercase>}, so all three flags were permanently false — the
     * same mismatch that had quietly disabled lock and unlock. Nothing on the
     * client read them, so nothing behaved wrongly; it was a trap for whoever
     * wired them up first.
     */
    private PayrollRunItemPermissionsDto resolvePermissions(PayrollRunItem item) {
        // The same permissions the endpoints themselves are guarded by, so the
        // screen cannot offer a button the server will refuse.
        boolean canLock = permissionService.hasPermission(AppPermission.PAYROLL_LOCK);
        boolean canApprove = permissionService.hasPermission(AppPermission.PAYROLL_HANDOVER);

        // Editing is not one permission: a payroll is open or closed by status,
        // and within an open one a restricted reader may still have no line of
        // their own. Both have to hold.
        boolean openForEditing = item != null && STATUS_DRAFT.equals(item.getStatus());
        // Only the adjustment-line grants count here: an item-field grant such
        // as the seeded hourly rate has its own flag below, and every line
        // write would still be refused (refuseUneditableLine), so counting it
        // would offer an edit mode with nothing editable in it.
        boolean mayChangeSomething = !payrollVisibilityPolicy.isRestrictedUser()
                || fieldAccessService.accessForCurrentUser().entrySet().stream()
                        .anyMatch(e -> !PayrollFieldAccessService.ITEM_FIELDS.contains(e.getKey())
                                && e.getValue().canEdit());

        /*
         * The two guards patch() applies, answered here so the screen and the
         * endpoint cannot disagree. Written out rather than derived from
         * openForEditing above: that one is DRAFT-only for everybody, which is
         * narrower than what the server actually accepts — payroll may still
         * correct a submitted month.
         */
        boolean canEditItem = item != null
                && !STATUS_LOCKED.equals(item.getStatus())
                && !(STATUS_APPROVED.equals(item.getStatus())
                        && payrollVisibilityPolicy.mustReopenApproved())
                && !(STATUS_SENT.equals(item.getStatus())
                        && payrollVisibilityPolicy.isRestrictedUser());

        // Sending is the same people as approving, but only an APPROVED payroll
        // has anything to send — answered here so the screen never offers a
        // button the endpoint would refuse.
        boolean canSend = canApprove && item != null && STATUS_APPROVED.equals(item.getStatus());

        return new PayrollRunItemPermissionsDto(
                openForEditing && mayChangeSomething,
                canEditItem,
                canLock,
                canApprove,
                canSend,
                mayEditItemField(PayrollFieldAccessService.FIELD_HOURLY_RATE),
                mayEditItemField(PayrollFieldAccessService.FIELD_TOTAL_NET_EARNINGS)
        );
    }

    private boolean mayViewLine(boolean applyFieldAccess,
                                Map<String, PayrollFieldAccessService.Access> access,
                                PayrollAdjustment a) {
        return !applyFieldAccess
                || !payrollVisibilityPolicy.isRestrictedUser()
                || access.getOrDefault(a.getPayrollAdjustmentCategory().getCode(), DENIED_ACCESS).canView();
    }

    private boolean mayEditLine(boolean applyFieldAccess,
                                Map<String, PayrollFieldAccessService.Access> access,
                                PayrollAdjustment a) {
        return !applyFieldAccess
                || !payrollVisibilityPolicy.isRestrictedUser()
                || access.getOrDefault(a.getPayrollAdjustmentCategory().getCode(), DENIED_ACCESS).canEdit();
    }

    /** Payroll edits its own figures; everybody else is told, per role, per field. */
    private boolean mayEditItemField(String fieldCode) {
        return !payrollVisibilityPolicy.isRestrictedUser()
                || fieldAccessService.accessTo(fieldCode).canEdit();
    }

    // ─── Private helpers ────────────────────────────────────────────────────

    /**
     * Copies aggregated fields from the monthly report into the payroll item,
     * recalculates payroll hours and base pay, then recalculates all summary
     * totals from adjustment lines.
     */
    private PayrollRunItem recalculateFromMonthlyReport(PayrollRunItem item, MonthlyReport mr,
                                                        PayrollSchemeScope scope) {

        // `scope` is what this employee's compensation scheme allows across this
        // month, resolved by the caller so that a payroll run resolves it once for
        // the whole batch. null means unrestricted.

        // EVERY DATE-EFFECTIVE VALUE IN THIS METHOD IS READ AT THIS DATE, never at
        // now(): the rate, the meal price, the transport price. The monthly
        // report's start date IS the payroll month and is NOT NULL, so the period
        // is always known and no fallback is needed. Reading these with now() is
        // what made recalculating March in July charge July's prices.
        LocalDate pricingDate = mr.getStartDate();

        // ── Operational totals from monthly report ────────────────────────────
        item.setTotalShiftMinutes(safe(mr.getTotalShiftMinutes()));
        item.setTotalWorkMinutes(safe(mr.getTotalWorkMinutes()));
        int paidAbsence   = safe(mr.getTotalAbsencePaidMinutes())   + safe(mr.getTotalSickLeavePaidMinutes());
        int unpaidAbsence = safe(mr.getTotalAbsenceUnpaidMinutes()) + safe(mr.getTotalSickLeaveUnpaidMinutes());
        item.setTotalAbsenceMinutes(paidAbsence + unpaidAbsence);
        item.setTotalPaidAbsenceMinutes(paidAbsence);
        item.setTotalUnpaidAbsenceMinutes(unpaidAbsence);
        item.setTotalCompensatedMinutes(0);
        item.setTotalApprovedMinutes(safe(mr.getTotalApprovedMinutes()));
        item.setTotalQuantity(safe(mr.getTotalQuantity()));
        item.setTotalScrap(safe(mr.getTotalScrap()));

        BigDecimal effectiveMinutes = mr.getTotalWeightedNormMinutes() != null
                ? mr.getTotalWeightedNormMinutes() : BigDecimal.ZERO;
        item.setTotalEffectiveMinutes(effectiveMinutes);

        // ── Performance metrics from monthly report ───────────────────────────
        item.setPerformanceRate(mr.getPerformanceRate());
        item.setApprovedPerformanceRate(mr.getApprovedPerformanceRate());
        item.setPerformanceCoefficient(mr.getPerformanceCoefficient());

        // ── Hourly rate: the rate in force FOR THIS PERIOD ────────────────────
        //
        // The value history first, because it is the only source that knows what
        // the rate was in March as opposed to what it is today. employees.hourly_rate
        // is the fallback for anyone the backfill could not reconstruct — it is
        // still today's truth, and reading it is exactly what happened before, so
        // the fallback can only reproduce old behaviour, never make it worse.
        //
        // NEITHER source having an answer leaves hourly_rate_system untouched,
        // which is also what happened before: 923 of 949 items calculate at rate 0
        // and must keep doing so. Overwriting with zero here would be a change
        // dressed up as a refactor.
        BigDecimal employeeRate = hourlyRateFor(item, pricingDate);
        if (employeeRate != null) {
            item.setHourlyRateSystem(employeeRate);
        } else if (safe(mr.getTotalWorkMinutes()) > 0) {
            // Worked minutes but no rate anywhere — no history period touching the
            // month and no legacy column. The month will price those minutes at
            // zero, which is a MISSING rate, not a decision to pay nothing. Said
            // loudly here so it is a log line to act on rather than a silent zero
            // on a payslip nobody questions. Enter a rate effective from the
            // employee's start date to clear it.
            log.warn("Employee {} has {} worked minute(s) in {} but no hourly rate in force — "
                            + "the month prices at 0. Enter a rate effective from their start date.",
                    item.getEmployee() != null ? item.getEmployee().getId() : null,
                    safe(mr.getTotalWorkMinutes()), YearMonth.from(pricingDate));
        }
        /*
         * Derived, and re-derived here on every recalculation — which is the
         * whole point of storing the typed rate and the mark separately. A rate
         * that was raised by a mark follows the system rate when THAT moves; a
         * typed rate goes on overriding it. Neither can be silently flattened by
         * the other, which the single `if (!overridden) setHourlyRate(system)`
         * this replaced could not express.
         *
         * Unconditional: an item whose employee has no rate at all still has to
         * end up with hourly_rate agreeing with its own three inputs.
         */
        applyDerivedHourlyRate(item);

        // ── Payroll minutes ───────────────────────────────────────────────────
        // The corrections are rows. Summing them rather than reading the column
        // means two corrections with different causes add up correctly, and one
        // can be withdrawn without anybody recomputing the other by hand.
        int minuteCorrection = payableMinuteCorrectionFor(item.getId());
        item.setManualAdjustedMinutes(minuteCorrection);   // derived; not persisted
        item.setTotalPayrollMinutes(safe(mr.getTotalWorkMinutes()) + minuteCorrection);

        // ── Meal allowance count + recalc total ───────────────────────────────
        //
        // Zeroed here, not merely hidden. totalNetEarnings adds
        // item.totalMealAllowanceAmount DIRECTLY, not through the adjustment
        // line, so suppressing only the adjustment row would remove the line
        // from the payslip while still paying the money.
        // The maths for these two lines now lives in a calculator each. This method
        // still writes both the item columns AND the adjustment rows — the double
        // bookkeeping is phase 4's to remove, not phase 3's.
        ComponentContext calcContext = componentContextFor(item, mr, pricingDate);

        ComponentResult meal = calculatorRegistry
                .require(CalculationKeys.MEAL_BY_ELIGIBLE_SHIFTS).calculate(calcContext);

        boolean mealAllowed = allowsAdjustmentCode(scope, "MEAL_ALLOWANCE");
        int mealCount = !mealAllowed ? 0 : intValue(meal.systemQuantity());

        BigDecimal mealSystemRate = meal.systemUnitAmount() != null
                ? meal.systemUnitAmount() : BigDecimal.ZERO;

        // STEP 2: the price a person set is read from the LINE, not from
        // meal_allowance_unit_amount_overridden. The column is still written, from
        // the line, until phase 7 drops it.
        Map<String, PayrollAdjustment> lines = calculatedLines(item.getId());
        PayrollAdjustment mealLine = lines.get("MEAL_ALLOWANCE");
        boolean mealPriceIsHuman = mealLine != null && mealAllowed
                && differsFromSystem(mealLine.getUnitAmount(), mealLine.getSystemUnitAmount());

        BigDecimal mealUnitAmt = mealPriceIsHuman ? mealLine.getUnitAmount() : mealSystemRate;
        BigDecimal totalMeal = mealUnitAmt.multiply(BigDecimal.valueOf(mealCount)).setScale(2, RoundingMode.HALF_UP);
        syncAdjustment(item.getId(), "MEAL_ALLOWANCE", totalMeal, meal, mealAllowed);

        // ── The two lines whose figure belongs to the EMPLOYEE ────────────────
        //
        // The fixed salary and the phone are dated per-employee values, and
        // nothing read them: FIXED_LD_AMOUNT existed only as a constant and
        // TELEPHONE_AMOUNT appeared nowhere in Java at all. Both lines were typed
        // on the payroll every month while the figure sat on the employee's card
        // doing nothing.
        applyEmployeeValueToLine(item, pricingDate, CAT_CODE_FIXED_SALARY,
                EmployeePayrollValueCodes.FIXED_LD_AMOUNT);
        applyEmployeeValueToLine(item, pricingDate, CAT_CODE_PHONE_CURRENT_MONTH,
                EmployeePayrollValueCodes.TELEPHONE_AMOUNT);

        // ── Transport allowance ───────────────────────────────────────────────
        // Same reasoning as the meal allowance above: the item column feeds the
        // total directly, so it has to be zeroed and not just left unlinked.
        //
        // THE UNIT PRICE IS NOW THE EMPLOYEE'S, NOT THE GLOBAL SETTING. Transport
        // is paid to some people and not others, at rates that differ per person,
        // so a single app_settings figure could never express it — which is why
        // transport_allowance_days was never computed and the whole line has been
        // structurally zero. An employee with no TRANSPORT_FIXED_MONTHLY in force gets 0,
        // and that is a correct answer rather than a fault.
        boolean transportAllowed = allowsAdjustmentCode(scope, CAT_CODE_TRANSPORT);
        ComponentResult transport = transportAllowed
                ? calculatorRegistry.require(CalculationKeys.TRANSPORT_BY_QUALIFYING_SHIFTS)
                        .calculate(calcContext)
                : ComponentResult.zero("EXCLUDED_BY_SCHEME");

        // The count and the unit price live on the TRANSPORT_ALLOWANCE line as
        // system_quantity and system_unit_amount — the item columns that used to
        // mirror them were read by nothing and are gone (2026-08-31-01).
        BigDecimal totalTransport = transport.systemAmount();

        // STEP 2: was total_transport_allowance_amount_overridden. is_overridden is
        // the modern record and carries a reason; has_manual_input covers the rows
        // that predate that rule and were settled without one.
        // transportAllowed for the same reason as the bonus above: an excluded line
        // is about to be zeroed, and its leftover amount is not somebody's decision.
        PayrollAdjustment transportLine = lines.get(CAT_CODE_TRANSPORT);
        boolean transportIsHuman = transportLine != null && transportAllowed
                && (Boolean.TRUE.equals(transportLine.getIsOverridden())
                    || (Boolean.TRUE.equals(transportLine.getHasManualInput())
                        && differsFromSystem(transportLine.getAmount(), transportLine.getSystemAmount())));

        syncAdjustment(item.getId(), CAT_CODE_TRANSPORT, totalTransport, transport,
                transportAllowed, !transportIsHuman);

        // ── Monthly bonus ─────────────────────────────────────────────────────
        // The base bonus and the hours tier are a rule, not a number somebody types
        // in every month. An override still wins: totalBonusAmountOverridden is
        // checked exactly as meal and transport are.
        //
        // WHETHER THE SCHEME PAYS IT is the scheme's MONTHLY_BONUS line in the
        // adjustment matrix — excluded, or ZERO for commercial staff — and NOT
        // allows_performance_bonus, which is the bonus on top of each worked
        // category (§7a). Reading that flag here too is what made it impossible
        // to give a foreign worker in montaža the monthly bonus without also
        // giving them the performance bonus (owner, 2026-12-14). Who among the
        // scheme's workers gets it is still their bonus category.
        //
        // bonusAllowed below is false for ZERO as well as for an excluded line —
        // exactly what it was for commercial staff when this read the flag — so
        // the line handling after it is unchanged for every existing scheme.
        EffectiveComponentConfig bonusConfig = scope == null ? null
                : scope.componentConfigByCode(CAT_CODE_BONUS);
        boolean bonusForcedZero = bonusConfig != null && bonusConfig.isForcedZero();
        boolean bonusAllowed = allowsAdjustmentCode(scope, CAT_CODE_BONUS) && !bonusForcedZero;
        ComponentResult bonus = bonusAllowed
                ? calculatorRegistry.require(CalculationKeys.MONTHLY_BONUS_FROM_RULES)
                        .calculate(calcContext)
                : ComponentResult.zero(bonusForcedZero
                        ? "SCHEME_PAYS_NO_BONUS" : "EXCLUDED_BY_SCHEME");

        // THE BONUS HAS TWO NAMED PARTS AND THE LINE CARRIES BOTH.
        //
        //   base       — the employee's own amount from bonus_categories, resolved
        //                for the period through employees_bonus_history, granted
        //                whole or not at all once the month's minimum hours are met
        //   correction — the hours tier from bonus_eligibility_rules
        //   total      — the two added together
        //
        // The line keeps `amount` as the EFFECTIVE TOTAL — what is paid, and what
        // the earnings sum reads — and `correction_amount` as the tier, so the
        // effective base is the difference. Narrowing amount to the base alone
        // would have meant changing that sum to amount + correction_amount in the
        // same breath, and getting the order of those two wrong is a bonus paid
        // twice.
        //
        // Nine item columns used to mirror this and are gone. They were written
        // from these same figures and read by nothing that had not already been
        // moved to the line.
        BigDecimal baseSystem = bonus.numericInput(MonthlyBonusCalculator.INPUT_BASE_BONUS)
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal correctionSystem = bonus.numericInput(MonthlyBonusCalculator.INPUT_TIER_BONUS)
                .setScale(2, RoundingMode.HALF_UP);

        PayrollAdjustment bonusLine = lines.get(CAT_CODE_BONUS);

        BigDecimal effectiveCorrection = correctionSystem;
        BigDecimal effectiveBase = baseSystem;
        boolean totalIsTyped = false;

        // A category the scheme excludes takes NOTHING from the line. Its row is
        // zeroed and un-applied later by neutraliseExcludedAdjustments, so reading
        // a leftover figure off it here and calling that a human's decision showed
        // a 4.000 bonus for an employee whose scheme pays none.
        if (bonusLine != null && bonusAllowed) {
            totalIsTyped = Boolean.TRUE.equals(bonusLine.getIsOverridden());

            if (differsFromSystem(bonusLine.getCorrectionAmount(), bonusLine.getSystemCorrectionAmount())) {
                effectiveCorrection = bonusLine.getCorrectionAmount();
            }
            BigDecimal lineBase = orZero(bonusLine.getAmount())
                    .subtract(orZero(bonusLine.getCorrectionAmount()));
            BigDecimal lineSystemBase = orZero(bonusLine.getSystemAmount())
                    .subtract(orZero(bonusLine.getSystemCorrectionAmount()));
            if (differsFromSystem(lineBase, lineSystemBase)) {
                effectiveBase = lineBase;
            }
        }

        if (!totalIsTyped) {
            BigDecimal totalBonus = effectiveBase.add(effectiveCorrection)
                    .setScale(2, RoundingMode.HALF_UP);
            syncAdjustment(item.getId(), CAT_CODE_BONUS, totalBonus, bonus, bonusAllowed);
            // The tier, recorded on the line beside the total it is part of.
            if (bonusLine != null) {
                bonusLine.setSystemCorrectionAmount(correctionSystem);
                bonusLine.setCorrectionAmount(effectiveCorrection);
                payrollAdjustmentRepository.save(bonusLine);
            }
        } else {
            // The rules' own figures still belong on the line, even though the
            // total is somebody's: that is how the panel shows what would
            // otherwise have been paid.
            syncAdjustment(item.getId(), CAT_CODE_BONUS, bonus.systemAmount(), bonus,
                    bonusAllowed, false);

            // A TYPED TOTAL HAS NO PARTS — that is what overriding a total means.
            //
            // Left alone, the parts kept whatever split preceded the override: one
            // real item read "base 0 + additional 2.000" beside a line holding
            // 2.000 as base. Subtracting the rules' tier from the typed figure is
            // no better — a total of 2.000 against a 2.500 tier gives a base of
            // MINUS 500, which is arithmetic nobody typed and nobody means.
            //
            // So the whole figure is the base and the additional is nothing: the
            // correction goes to zero and the total stays where it was put. The
            // panel then reads "2.000 + 0 = 2.000", which is what somebody decided;
            // the rules' figures are still there as system_amount and
            // system_correction_amount.
            if (bonusLine != null) {
                bonusLine.setSystemCorrectionAmount(correctionSystem);
                bonusLine.setCorrectionAmount(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
                payrollAdjustmentRepository.save(bonusLine);
            }
        }

        // ── previousNetPayableAmount — from previous month's item for this employee ──
        if (item.getPeriod() != null && item.getEmployee() != null) {
            LocalDate prevPeriod = item.getPeriod().minusMonths(1).withDayOfMonth(1);
            payrollRunItemRepository.findByEmployee_IdAndPeriod(item.getEmployee().getId(), prevPeriod)
                    .stream().findFirst()
                    .ifPresent(prev -> item.setPreviousNetPayableAmount(prev.getNetPayableAmount()));
        }

        // ── Populate item categories from monthly report categories ───────────
        neutraliseExcludedAdjustments(item, scope);
        populateItemCategoriesFromMonthlyReport(item, mr, scope);

        // ── Recalculate summary totals from adjustment lines ──────────────────
        recalculateSummaryTotals(item);

        // ── Version stamp ─────────────────────────────────────────────────────
        item.setBasedOnVersion(mr.getVersion());
        item.setNeedsRecalculation(false);
        item.setUpdatedAt(OffsetDateTime.now());

        log.info("PayrollRunItem {} recalculated from monthly_report id={} version={}",
                item.getId(), mr.getId(), mr.getVersion());

        return payrollRunItemRepository.save(item);
    }

    /**
     * After a user-initiated patch, propagates relevant changes to the next month's
     * unlocked item for the same employee:
     * <ul>
     *   <li>{@code PHONE_PREVIOUS_MONTH} adjustment ← current item's {@code currentMonthTelephone}</li>
     *   <li>{@code previousNetPayableAmount}         ← current item's {@code netPayableAmount}</li>
     * </ul>
     * Runs {@link #recalculateSummaryTotals} on the next item after updating.
     */
    private void propagateToNextMonthItem(PayrollRunItem item) {
        if (item.getPeriod() == null || item.getEmployee() == null) return;

        LocalDate nextPeriod = item.getPeriod().plusMonths(1).withDayOfMonth(1);
        payrollRunItemRepository
                .findUnlockedByEmployee_IdAndPeriod(item.getEmployee().getId(), nextPeriod)
                .stream().findFirst()
                .ifPresent(next -> {
                    boolean nextDirty = false;

                    // Update PHONE_PREVIOUS_MONTH from THIS month's phone LINE.
                    // It used to come from the column beside it, which meant a
                    // phone entered on the line alone was never charged on.
                    final BigDecimal phoneFinal = payrollAdjustmentRepository
                            .findByItemIdAndCategoryCode(item.getId(), "PHONE_CURRENT_MONTH")
                            .map(PayrollAdjustment::getAmount)
                            .orElse(BigDecimal.ZERO);
                    payrollAdjustmentRepository
                            .findByItemIdAndCategoryCode(next.getId(), "PHONE_PREVIOUS_MONTH")
                            .ifPresent(adj -> {
                                adj.setAmount(phoneFinal);
                                adj.setSystemAmount(phoneFinal);
                                adj.setUpdatedAt(OffsetDateTime.now());
                                payrollAdjustmentRepository.save(adj);
                            });

                    // Update previousNetPayableAmount
                    if (item.getNetPayableAmount() != null) {
                        next.setPreviousNetPayableAmount(item.getNetPayableAmount());
                        nextDirty = true;
                    }

                    if (nextDirty) {
                        recalculateSummaryTotals(next);
                        next.setUpdatedAt(OffsetDateTime.now());
                        payrollRunItemRepository.save(next);
                        log.info("Propagated phone/netPayable from PayrollRunItem {} to next-month item {}",
                                item.getId(), next.getId());
                    }
                });
    }

    /**
     * Recalculates all financial summary fields from scratch:
     * <ul>
     *   <li>totalNetEarnings = SUM(categories.amount) + SUM(applied ADDITIONS adj)</li>
     *   <li>previouslyPaidAmount  = SUM(applied SETTLEMENTS adj)</li>
     *   <li>currentBalanceAmount  = totalNetEarnings - previouslyPaidAmount</li>
     *   <li>previousNetPayableAmount — must already be set on the item (set at init / month-recalc)</li>
     *   <li>netPayableAmount       = previousNetPayableAmount + currentBalanceAmount</li>
     * </ul>
     */
    public void recalculateSummaryTotals(PayrollRunItem item) {
        List<PayrollAdjustment> adjustments = payrollAdjustmentRepository
                .findByPayrollRunItemIdWithCategory(item.getId());

        List<PayrollRunItemCategory> categories = payrollRunItemCategoryRepository
                .findByPayrollRunItemIdWithWorkCodeCategory(item.getId());

        // The arithmetic lives in PayrollTotals so a filtered view can evaluate
        // the SAME expression over fewer lines. Two call sites, one formula.
        PayrollTotals totals = PayrollTotals.of(categories, adjustments, item.getPreviousNetPayableAmount());

        item.setTotalNetEarnings(totals.totalNetEarnings());
        item.setPreviouslyPaidAmount(totals.previouslyPaidAmount());
        item.setCurrentBalanceAmount(totals.currentBalanceAmount());
        item.setNetPayableAmount(totals.netPayableAmount());

        writeDerivedSettlementLines(item);
    }

    /**
     * The two lines that SHOW a total rather than contributing to one.
     *
     * <p>Written here, at the end of the summary, because they are projections of
     * numbers this method has just computed — {@code previouslyPaidAmount} and
     * {@code previousNetPayableAmount}. Computing them anywhere else would let the
     * payslip disagree with its own total.
     *
     * <p>Both sit in sections that reach no balance ({@code SETTLEMENTS_SUM} and
     * {@code BALANCE}) and that is essential, not incidental:
     * {@code PAID_PREVIOUS_PERIOD} IS the settlements sum, so counting it among
     * them would deduct everything twice, and {@code PREVIOUS_BALANCE} is already
     * inside {@code netPayableAmount}.
     */
    private void writeDerivedSettlementLines(PayrollRunItem item) {
        MonthlyReport mr = item.getMonthlyReport();
        if (mr == null || mr.getStartDate() == null) {
            log.debug("PayrollRunItem {} has no period — skipping the derived settlement lines",
                    item.getId());
            return;
        }
        ComponentContext ctx = componentContextFor(item, mr, mr.getStartDate());

        ComponentResult paid = calculatorRegistry
                .require(CalculationKeys.PAID_PREVIOUS_PERIOD_SUM).calculate(ctx);
        syncAdjustment(item.getId(), "PAID_PREVIOUS_PERIOD", paid.systemAmount(), paid, true);

        ComponentResult carried = calculatorRegistry
                .require(CalculationKeys.PREVIOUS_BALANCE_CARRIED).calculate(ctx);
        syncAdjustment(item.getId(), "PREVIOUS_BALANCE", carried.systemAmount(), carried, true);
    }

    /** Re-fetches with the monthly report joined and recalculates if version is stale or needs_recalculation is set. */
    private PayrollRunItem refreshIfStale(PayrollRunItem item, ScopeSource scopes) {
        return payrollRunItemRepository.findByIdWithMonthlyReport(item.getId())
                .map(fresh -> {
                    MonthlyReport mr = fresh.getMonthlyReport();
                    if (mr == null) return fresh;

                    // WHICH ROWS EXIST AND WHAT THEY ARE WORTH ARE GUARDED
                    // DIFFERENTLY, and this is why. monthly_reports.version
                    // tracks the CONTENT of the report, so it is the right guard
                    // for the amounts. It says nothing about the ROW SET, which
                    // also depends on the employee's compensation scheme — and
                    // moving an employee to another scheme does not touch the
                    // monthly report at all.
                    //
                    // So the row set is reconciled first, unconditionally. It is
                    // a cheap idempotent INSERT of what is missing and never
                    // touches an amount. Without it an item that was refreshed
                    // before a scheme change looks up to date forever and simply
                    // never grows the row its work now lands on.
                    PayrollSchemeScope scope = scopes.scopeOf(fresh);
                    boolean addedRowWithActivity = reconcileItemCategories(fresh, mr, scope);

                    Integer latest = mr.getVersion();
                    Integer used   = fresh.getBasedOnVersion();
                    boolean versionStale   = latest != null && !latest.equals(used);
                    boolean flaggedForRecalc = Boolean.TRUE.equals(fresh.getNeedsRecalculation());
                    if (!versionStale && !flaggedForRecalc && !addedRowWithActivity) return fresh;
                    return recalculateFromMonthlyReport(fresh, mr, scope);
                })
                .orElse(item);
    }

    /**
     * Give the item a row for every category it can legitimately carry.
     *
     * <p>Two sources, unioned:
     * <ul>
     *   <li>what the employee's scheme says is payable — so a category work is
     *       mapped INTO gets its row even in a month with no activity yet, which
     *       is what makes it a category this worker type "has";</li>
     *   <li>what the monthly report actually has activity in — the money-safety
     *       net, applied whatever the scheme says, because a row missing here
     *       means those minutes never reach payroll.</li>
     * </ul>
     *
     * <p>Only inserts. Never deletes and never touches an amount, so it is safe
     * to run on any read.
     *
     * @return true when a row was added that the monthly report has activity for,
     *         meaning the amounts are now out of date and must be recalculated
     */
    private boolean reconcileItemCategories(PayrollRunItem item, MonthlyReport mr,
                                            PayrollSchemeScope scope) {
        if (STATUS_LOCKED.equals(item.getStatus())) {
            return false;
        }

        java.util.Set<Long> existing = payrollRunItemCategoryRepository
                .findByPayrollRunItemIdWithWorkCodeCategory(item.getId()).stream()
                .map(c -> c.getWorkCodeCategory().getId())
                .collect(java.util.stream.Collectors.toSet());

        java.util.Map<Long, Integer> monthlyMinutes = monthlyReportCategoryRepository
                .findByMonthlyReportIdWithCategory(mr.getId()).stream()
                .collect(java.util.stream.Collectors.toMap(
                        c -> c.getWorkCodeCategory().getId(),
                        c -> safe(c.getTotalMinutes()),
                        (a, b) -> a));

        /*
         * A ROW THAT EXISTS BUT DISAGREES IS ALSO STALE.
         *
         * This used to answer only "is a row MISSING", and that left a hole the
         * shop floor fell into. A payroll run creates a row for every category in
         * the scheme up front, so the row is already there at zero; and when the
         * monthly report gains minutes without its own columns changing, its
         * version does not move either. Nothing was missing, nothing was flagged,
         * nothing looked stale — and the payslip went on showing 0h for a
         * category the month had 180 minutes of.
         *
         * That is exactly what happened to absences: total_absence_unpaid_minutes
         * had the same value before and after they became category rows, so the
         * report row was byte-identical and only monthly_report_categories moved.
         *
         * Summed per category on both sides, deliberately. The copy below keys on
         * (category, coefficient) and the two sides may split the same category
         * differently; comparing sums cannot miss a real difference, and the worst
         * an imprecise match costs is one recalculation that writes the same
         * numbers back.
         */
        java.util.Map<Long, Integer> itemMinutesByCategory = payrollRunItemCategoryRepository
                .findByPayrollRunItemIdWithWorkCodeCategory(item.getId()).stream()
                .collect(java.util.stream.Collectors.groupingBy(
                        c -> c.getWorkCodeCategory().getId(),
                        java.util.stream.Collectors.summingInt(c -> safe(c.getTotalMinutes()))));
        java.util.Map<Long, Integer> monthlyMinutesByCategory = monthlyReportCategoryRepository
                .findByMonthlyReportIdWithCategory(mr.getId()).stream()
                .collect(java.util.stream.Collectors.groupingBy(
                        c -> c.getWorkCodeCategory().getId(),
                        java.util.stream.Collectors.summingInt(c -> safe(c.getTotalMinutes()))));

        boolean disagrees = monthlyMinutesByCategory.entrySet().stream()
                .anyMatch(e -> !e.getValue().equals(itemMinutesByCategory.get(e.getKey())));

        java.util.Set<Long> wanted = new java.util.HashSet<>(monthlyMinutes.keySet());
        if (scope != null) {
            wanted.addAll(scope.allowedWorkCategoryIds());
        }
        wanted.removeAll(existing);
        if (wanted.isEmpty()) {
            if (disagrees) {
                log.info("PayrollRunItem {}: category minutes disagree with the monthly report — recalculating",
                        item.getId());
            }
            return disagrees;
        }

        List<com.aleksandarparipovic.marel_app.work_code.WorkCodeCategory> categories =
                workCodeCategoryRepository.findAllById(wanted);

        boolean addedWithActivity = false;
        for (var category : categories) {
            payrollRunItemCategoryRepository.save(newItemCategory(item, category));
            if (monthlyMinutes.getOrDefault(category.getId(), 0) > 0) {
                addedWithActivity = true;
            }
        }

        log.info("PayrollRunItem {}: added {} missing category row(s){}",
                item.getId(), categories.size(),
                addedWithActivity || disagrees ? " — recalculating" : "");
        return addedWithActivity || disagrees;
    }

    /** Every applied, unarchived correction for this item, as one signed number. */
    private int payableMinuteCorrectionFor(Long itemId) {
        return timeAdjustmentRepository.sumPayableMinutesFor(itemId);
    }

    /**
     * Put the item's single manual time correction at {@code minutes}.
     *
     * <p>One row, because that is what the one integer on the item could express
     * and nothing more; a second cause gets its own row through the dedicated
     * API, not through this patch field. Zero means "there is no correction", so
     * the row is archived rather than stored as a zero the database would reject
     * anyway.
     *
     * <p>The reason is compulsory when the category says so, which is the whole
     * reason the table exists. Rejected here with a clear message rather than
     * left to the trigger, which would surface as a raw SQL error.
     */
    private void syncManualTimeCorrection(PayrollRunItem item, int minutes, String reason) {
        PayrollTimeAdjustmentCategory category = timeAdjustmentCategoryRepository
                .findByCode(PayrollTimeAdjustmentCategory.CODE_MANUAL_CORRECTION)
                .orElseThrow(() -> new IncompletePayrollConfigurationException(
                        "Kategorija korekcije vremena \"MANUAL_CORRECTION\" ne postoji."));

        PayrollTimeAdjustment existing = timeAdjustmentRepository
                .findByItemIdWithCategory(item.getId()).stream()
                .filter(t -> t.getCategory().getId().equals(category.getId()))
                .findFirst().orElse(null);

        if (minutes == 0) {
            if (existing != null) {
                existing.setIsApplied(false);
                existing.setArchivedAt(OffsetDateTime.now());
                existing.setEditedBy(currentUserService.getCurrentUserId());
                existing.setEditedAt(OffsetDateTime.now());
                timeAdjustmentRepository.save(existing);
            }
            // The in-flight object, so this request's own response is right. It is
            // not persisted — the archived row above is what says there is no
            // correction any more.
            item.setManualAdjustedMinutes(0);
            return;
        }

        if (minutes < 0 && !Boolean.TRUE.equals(category.getAllowNegative())) {
            throw new ConflictException("Korekcija vremena ne može biti negativna.");
        }
        if (minutes > 0 && !Boolean.TRUE.equals(category.getAllowPositive())) {
            throw new ConflictException("Korekcija vremena ne može biti pozitivna.");
        }

        boolean changed = existing == null || !Integer.valueOf(minutes).equals(existing.getMinutes());
        String effectiveReason = reason != null && !reason.isBlank()
                ? reason
                : (existing != null ? existing.getReason() : null);

        if (Boolean.TRUE.equals(category.getRequireReason())
                && changed
                && (effectiveReason == null || effectiveReason.isBlank())) {
            throw new ConflictException("Razlog je obavezan za korekciju radnog vremena.");
        }

        if (existing == null) {
            timeAdjustmentRepository.save(PayrollTimeAdjustment.builder()
                    .payrollRunItem(item)
                    .category(category)
                    .systemMinutes(0)
                    .minutes(minutes)
                    .hasManualInput(true)
                    .reason(effectiveReason)
                    .isApplied(true)
                    .createdBy(currentUserService.getCurrentUserId())
                    .build());
        } else if (changed
                || !java.util.Objects.equals(effectiveReason, existing.getReason())
                || !Boolean.TRUE.equals(existing.getIsApplied())
                || existing.getArchivedAt() != null) {
            existing.setMinutes(minutes);
            existing.setReason(effectiveReason);
            existing.setHasManualInput(true);
            existing.setIsApplied(true);
            existing.setArchivedAt(null);
            existing.setEditedBy(currentUserService.getCurrentUserId());
            existing.setEditedAt(OffsetDateTime.now());
            timeAdjustmentRepository.save(existing);
        }
        // ELSE: THE SAME CORRECTION, SENT AGAIN — nothing is written.
        //
        // Saving anyway would still move edited_by and edited_at, so the row would
        // change and its audit trigger would record an entry. Re-opening a payroll
        // and pressing save would then read as an edit to somebody's paid time.
        // The trail is for decisions, and re-confirming is not one.
        item.setManualAdjustedMinutes(minutes);
    }

    // ── The performance mark (ocena) ────────────────────────────────────────
    //
    // TWO DECISIONS BY TWO PEOPLE, and that is the whole shape of this feature.
    // A supervisor (or an administrator) says what the month was worth; only an
    // administrator turns that into money. Giving a mark changes no figure —
    // which is what makes it safe for the person who knows the work to give one
    // without also holding the payroll.

    /**
     * Records the mark — a šifarnik version chosen by id — or takes it away
     * when {@code markId} is null.
     *
     * <p>The chosen version must be IN FORCE on the first day of the payroll
     * month ({@code period}): that is the whole point of referencing a dated
     * row, the month pins what the ocena was worth. Choosing one always clears
     * the LEGACY typed multiplier (V58's CHECK refuses a row carrying both).
     *
     * <p>When the CHOOSER also holds PAYROLL_MARK_APPLY, the chosen mark goes
     * in force in the same breath — the owner's rule: picking an ocena IS the
     * decision, and a second click would be the same person deciding twice.
     * A chooser with only PAYROLL_MARK_EDIT still moves no money: the mark is
     * recorded unapplied and whoever holds APPLY puts it in force, so the
     * two-person split survives exactly where it existed — a supervisor's
     * opinion never pays anybody by itself.
     */
    @Transactional
    public PayrollRunItemDetailResponse setPerformanceMark(Long id, Long markId) {
        PayrollRunItem item = loadEditableItem(id);
        markHumanDecision(id);

        if (markId == null) {
            boolean wasApplied = Boolean.TRUE.equals(item.getPerformanceMarkApplied());
            item.setPerformanceMark(null);
            item.setPerformanceMarkRef(null);
            item.setPerformanceMarkBy(null);
            item.setPerformanceMarkAt(null);
            clearAppliedMark(item);
            if (wasApplied) {
                // The rate was the adjusted one; with no mark left it is the
                // base again.
                applyDerivedHourlyRate(item);
                recalculateCategoriesForHourlyRate(id, item.getHourlyRate());
            }
        } else {
            com.aleksandarparipovic.marel_app.performance_mark.PerformanceMark mark =
                    performanceMarkRepository.findById(markId)
                            .orElseThrow(() -> new IllegalArgumentException("Ocena ne postoji: " + markId));
            LocalDate monthStart = item.getPeriod() != null
                    ? item.getPeriod()
                    : item.getMonthlyReport() != null ? item.getMonthlyReport().getStartDate() : null;
            if (mark.getArchivedAt() != null
                    || monthStart == null
                    || mark.getValidFrom().isAfter(monthStart)
                    || (mark.getValidTo() != null && mark.getValidTo().isBefore(monthStart))) {
                throw new ConflictException(
                        "Izabrana ocena ne važi za ovaj mesec. Osvežite stranicu i izaberite ocenu iz ponuđene liste.");
            }

            boolean wasApplied = Boolean.TRUE.equals(item.getPerformanceMarkApplied());
            item.setPerformanceMarkRef(mark);
            // The šifarnik reference replaces the legacy typed multiplier.
            item.setPerformanceMark(null);
            item.setPerformanceMarkBy(requireCurrentUser());
            item.setPerformanceMarkAt(OffsetDateTime.now());
            // The OLD mark's force never survives a new choice.
            clearAppliedMark(item);

            boolean chooserMayApply = permissionService.hasPermission(AppPermission.PAYROLL_MARK_APPLY);
            if (chooserMayApply) {
                item.setPerformanceMarkApplied(true);
                item.setPerformanceMarkAppliedBy(requireCurrentUser());
                item.setPerformanceMarkAppliedAt(OffsetDateTime.now());
            }
            if (chooserMayApply || wasApplied) {
                applyDerivedHourlyRate(item);
                recalculateCategoriesForHourlyRate(id, item.getHourlyRate());
            }
        }

        recalculateSummaryTotals(item);
        item.setUpdatedAt(OffsetDateTime.now());
        payrollRunItemRepository.save(item);

        return getDetails(item.getMonthlyReport() != null ? item.getMonthlyReport().getId() : null);
    }

    /**
     * Puts the mark in force: the rate becomes the base multiplied by it.
     *
     * <p>The base is NOT read out of hourly_rate. It is
     * {@code COALESCE(typed, system)}, which is why applying twice cannot
     * compound and why the system rate moving later carries the mark with it.
     */
    @Transactional
    public PayrollRunItemDetailResponse applyPerformanceMark(Long id) {
        PayrollRunItem item = loadEditableItem(id);
        markHumanDecision(id);

        if (!item.hasPerformanceMark()) {
            throw new ConflictException("Ovom obračunu nije dodeljena ocena, pa nema šta da se primeni.");
        }
        if (Boolean.TRUE.equals(item.getPerformanceMarkApplied())) {
            throw new ConflictException("Ocena je već primenjena na ovaj obračun.");
        }

        item.setPerformanceMarkApplied(true);
        item.setPerformanceMarkAppliedBy(requireCurrentUser());
        item.setPerformanceMarkAppliedAt(OffsetDateTime.now());

        applyDerivedHourlyRate(item);
        recalculateCategoriesForHourlyRate(id, item.getHourlyRate());
        recalculateSummaryTotals(item);
        item.setUpdatedAt(OffsetDateTime.now());
        payrollRunItemRepository.save(item);

        return getDetails(item.getMonthlyReport() != null ? item.getMonthlyReport().getId() : null);
    }

    /**
     * Takes the mark out of force. The rate returns to its base.
     *
     * <p>Always available, which was the requirement: whatever the mark did to
     * the rate can be undone. It is exact rather than a division — the base was
     * never overwritten, so there is nothing to reconstruct and no rounding to
     * lose.
     */
    @Transactional
    public PayrollRunItemDetailResponse revertPerformanceMark(Long id) {
        PayrollRunItem item = loadEditableItem(id);
        markHumanDecision(id);

        if (!Boolean.TRUE.equals(item.getPerformanceMarkApplied())) {
            throw new ConflictException("Ocena nije primenjena na ovaj obračun.");
        }

        clearAppliedMark(item);

        applyDerivedHourlyRate(item);
        recalculateCategoriesForHourlyRate(id, item.getHourlyRate());
        recalculateSummaryTotals(item);
        item.setUpdatedAt(OffsetDateTime.now());
        payrollRunItemRepository.save(item);

        return getDetails(item.getMonthlyReport() != null ? item.getMonthlyReport().getId() : null);
    }

    /**
     * The same two doors {@code patch} goes through, and for the same reasons:
     * a locked month is a record of what was paid, and a month the shop floor
     * has handed over is theirs no longer.
     *
     * <p>Written out here rather than reused from patch() because patch()
     * interleaves them with its own field checks; sharing would have meant
     * either moving those or passing flags to say which to skip.
     */
    private PayrollRunItem loadEditableItem(Long id) {
        PayrollRunItem item = payrollRunItemRepository.findByIdWithMonthlyReport(id)
                .orElseThrow(() -> new IllegalArgumentException("Stavka obračuna nije pronađena (id: " + id + ")."));

        if (STATUS_LOCKED.equals(item.getStatus())) {
            throw new ConflictException("Obračun je zaključan i više se ne menja.");
        }
        refuseIfClosedForCaller(item);
        return item;
    }

    /**
     * Who is doing this. Required rather than optional: the schema refuses a
     * mark that nobody signed, and an unattributable change to somebody's pay is
     * the thing this table's audit exists to prevent.
     */
    private com.aleksandarparipovic.marel_app.user.User requireCurrentUser() {
        Long userId = currentUserService.getCurrentUserId();
        if (userId == null) {
            throw new ConflictException("Ocenu može da upiše samo prijavljeni korisnik.");
        }
        return userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("Korisnik nije pronađen: " + userId));
    }

    private static int safe(Integer v) { return v != null ? v : 0; }

    private void initializeCreateDefaults(PayrollRunItem item) {
        if (item.getTotalShiftMinutes() == null)       item.setTotalShiftMinutes(0);
        if (item.getTotalWorkMinutes() == null)         item.setTotalWorkMinutes(0);
        if (item.getTotalAbsenceMinutes() == null)      item.setTotalAbsenceMinutes(0);
        if (item.getTotalPaidAbsenceMinutes() == null)  item.setTotalPaidAbsenceMinutes(0);
        if (item.getTotalUnpaidAbsenceMinutes() == null) item.setTotalUnpaidAbsenceMinutes(0);
        if (item.getTotalCompensatedMinutes() == null)  item.setTotalCompensatedMinutes(0);
        if (item.getTotalApprovedMinutes() == null)     item.setTotalApprovedMinutes(0);
        if (item.getTotalQuantity() == null)            item.setTotalQuantity(0);
        if (item.getTotalScrap() == null)               item.setTotalScrap(0);
        if (item.getTotalEffectiveMinutes() == null)    item.setTotalEffectiveMinutes(BigDecimal.ZERO);
        if (item.getTotalWorkDays() == null)            item.setTotalWorkDays(0);
        if (item.getTotalPaidDays() == null)            item.setTotalPaidDays(0);
        if (item.getTotalAbsenceDays() == null)         item.setTotalAbsenceDays(0);

        if (item.getTotalPayrollMinutes() == null)      item.setTotalPayrollMinutes(0);

        if (item.getStatus() == null)                   item.setStatus(STATUS_DRAFT);

        if (item.getHourlyRate() == null)               item.setHourlyRate(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
        if (item.getHourlyRateSystem() == null)         item.setHourlyRateSystem(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
        if (item.getHourlyRateOverridden() == null)     item.setHourlyRateOverridden(false);
        // NOT NULL in the schema, and false is the honest default: a brand new
        // item has no mark, so it cannot have one in force.
        if (item.getPerformanceMarkApplied() == null)   item.setPerformanceMarkApplied(false);


        if (item.getPreviouslyPaidAmount() == null)     item.setPreviouslyPaidAmount(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
        // previousNetPayableAmount is populated from the previous period — leave null on creation
        if (item.getCurrentBalanceAmount() == null)     item.setCurrentBalanceAmount(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
        if (item.getNetPayableAmount() == null)         item.setNetPayableAmount(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));

        if (item.getCurrencyCode() == null)             item.setCurrencyCode(DEFAULT_CURRENCY);
        if (item.getCalcVersion() == null)              item.setCalcVersion(DEFAULT_CALC_VERSION);
        if (item.getNeedsRecalculation() == null)       item.setNeedsRecalculation(false);

        if (item.getCreatedAt() == null)                item.setCreatedAt(OffsetDateTime.now());
    }
}
