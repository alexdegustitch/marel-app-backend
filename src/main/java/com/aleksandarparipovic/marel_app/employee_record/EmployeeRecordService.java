package com.aleksandarparipovic.marel_app.employee_record;

import com.aleksandarparipovic.marel_app.auth.CurrentUserService;
import com.aleksandarparipovic.marel_app.common.ConflictException;
import com.aleksandarparipovic.marel_app.common.LikePattern;
import com.aleksandarparipovic.marel_app.employee.Employee;
import com.aleksandarparipovic.marel_app.employee.repository.EmployeeRepository;
import com.aleksandarparipovic.marel_app.employee_record.dto.EmployeeRecordCreateResponse;
import com.aleksandarparipovic.marel_app.employee_record.dto.EmployeeRecordDto;
import com.aleksandarparipovic.marel_app.employee_record.dto.EmployeeRecordEmployeeInfo;
import com.aleksandarparipovic.marel_app.employee_record.dto.EmployeeRecordInfo;
import com.aleksandarparipovic.marel_app.employee_record.dto.EmployeeRecordListRow;
import com.aleksandarparipovic.marel_app.employee_record.dto.EmployeeRecordMonthAggregate;
import com.aleksandarparipovic.marel_app.employee_record.dto.EmployeeRecordShiftGlance;
import com.aleksandarparipovic.marel_app.employee_record.dto.EmployeeRecordRecentDto;
import com.aleksandarparipovic.marel_app.employee_record.dto.EmployeeRecordMissing;
import com.aleksandarparipovic.marel_app.employee_record.dto.EmployeeRecordSearchHit;
import com.aleksandarparipovic.marel_app.employee_record.dto.EmployeeWithoutRecord;
import com.aleksandarparipovic.marel_app.employee_record.dto.EmployeeRecordYearOverview;
import com.aleksandarparipovic.marel_app.employee_record.dto.RecentEmployeeRecordDto;
import com.aleksandarparipovic.marel_app.employee_record.repository.EmployeeRecordRepository;
import com.aleksandarparipovic.marel_app.payroll_run.event.PayrollMonthInitEvent;

import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class EmployeeRecordService {

    private final EmployeeRecordRepository employeeRecordRepository;
    private final EmployeeRepository employeeRepository;
    private final CurrentUserService currentUserService;
    private final ApplicationEventPublisher eventPublisher;
    private final com.aleksandarparipovic.marel_app.payroll_run.PayrollRunRepository payrollRunRepository;

    @Transactional
    public EmployeeRecord getOrCreateMonthlyRecord(Long employeeId, LocalDate workDate) {
        LocalDate monthStart = YearMonth.from(workDate).atDay(1);

        return employeeRecordRepository.findByEmployeeIdAndStartDate(employeeId, monthStart)
                .orElseGet(() -> {
                    EmployeeRecord created = createMonthlyRecord(employeeId, monthStart);
                    joinStartedPayrollMonth(created, monthStart);
                    return created;
                });
    }

    /**
     * A karton that appears in a month whose payroll is ALREADY running joins it:
     * its monthly report and payroll item are created for this one karton, the
     * way "Kreiraj kartone" creates them for the whole month.
     *
     * <p>Without this, a worker hired — or given their first shift — after the
     * month was opened had a karton and figures but no payroll, the payroll
     * screen could not open, and "Kreiraj kartone" was no longer offered because
     * the month already had kartoni.
     *
     * <p>A month NOBODY has started is left alone, deliberately: adding one person
     * must not start a whole month's payroll behind the administrator's back.
     * That month is started by a person ("Kreiraj kartone" on an empty month, or
     * "Pokreni obračun za mesec" on the payroll screen).
     *
     * <p>Through the same after-commit event as the bulk path, so the karton is
     * visible to the initialization and a failure there cannot roll back the
     * write that created the karton.
     */
    private void joinStartedPayrollMonth(EmployeeRecord created, LocalDate monthStart) {
        if (payrollRunRepository
                .findFirstByReportYearAndReportMonth(monthStart.getYear(), monthStart.getMonthValue())
                .isEmpty()) {
            return;
        }
        publishInitEvent(monthStart.getYear(), monthStart.getMonthValue(), List.of(created.getId()));
    }

    /**
     * The same karton, for code that is about to WRITE a shift into it.
     *
     * <p>Refuses when the karton has been withdrawn. Without this, entering a
     * shift would quietly resurrect work under an archived karton — the row
     * would hang off a month nobody can see, and its hours would still reach the
     * recalculation. The plain {@link #getOrCreateMonthlyRecord} stays
     * unguarded on purpose: the recalc workers and the monthly report build
     * DERIVED data from what is already there, and an archived month must still
     * be able to settle at zero rather than crash the queue.
     */
    @Transactional
    public EmployeeRecord getOrCreateMonthlyRecordForWriting(Long employeeId, LocalDate workDate) {
        EmployeeRecord record = getOrCreateMonthlyRecord(employeeId, workDate);
        if (record.getArchivedAt() != null) {
            throw new ConflictException(
                    "Karton za " + YearMonth.from(workDate).getMonthValue() + "/" + workDate.getYear()
                            + " je arhiviran. Vratite ga iz arhive pa onda unosite smene.");
        }
        return record;
    }

    private EmployeeRecord createMonthlyRecord(Long employeeId, LocalDate monthStart) {
        Employee employee = employeeRepository.findById(employeeId)
                .orElseThrow(() -> new EntityNotFoundException("Radnik nije pronađen (id: " + employeeId + ")."));

        EmployeeRecord record = EmployeeRecord.builder()
                .employee(employee)
                .startDate(monthStart)
                .active(Boolean.TRUE)
                .build();

        try {
            return employeeRecordRepository.save(record);
        } catch (DataIntegrityViolationException ex) {
            return employeeRecordRepository.findByEmployeeIdAndStartDate(employeeId, monthStart)
                    .orElseThrow(() -> ex);
        }
    }

    public List<EmployeeRecordDto> findLastThreePerMonthForSupervisor(int year, int month){
        OffsetDateTime start = YearMonth.of(year, month).atDay(1).atStartOfDay().atOffset(ZoneOffset.UTC);
        OffsetDateTime end = start.plusMonths(1);
        Long userId = currentUserService.getCurrentUserId();
        return employeeRecordRepository.findLastThreePerMonthForSupervisor(userId, start, end);
    }

    @Transactional(readOnly = true)
    public EmployeeRecordEmployeeInfo getByEmployeeRecordId(Long id) {
        return employeeRecordRepository.findDtoById(id)
                .orElseThrow(() -> new EntityNotFoundException("Karton nije pronađen (id: " + id + ")."));
    }

    @Transactional(readOnly = true)
    public boolean existsForEmployeeAndMonth(Long employeeId, int year, int month) {
        LocalDate startDate = YearMonth.of(year, month).atDay(1);
        return employeeRecordRepository.existsByEmployeeIdAndStartDate(employeeId, startDate);
    }

    /**
     * The id of one employee's karton for one month, or empty when there is none.
     *
     * <p>Beside {@link #existsForEmployeeAndMonth} rather than replacing it: that
     * one answers a yes/no the create-records screen asks before writing, and
     * changing what it returns would change a contract several callers rely on.
     * This one exists so a screen holding an employee and a month — the worker's
     * calendar — can LINK to the karton instead of only knowing that one is there.
     *
     * <p>A karton's {@code start_date} is the first of its month, which is what
     * {@code createRecordsForMonth} writes; the lookup is that same key read back.
     */
    @Transactional(readOnly = true)
    public Optional<Long> findRecordIdForEmployeeAndMonth(Long employeeId, int year, int month) {
        LocalDate startDate = YearMonth.of(year, month).atDay(1);
        return employeeRecordRepository
                .findByEmployeeIdAndStartDate(employeeId, startDate)
                .map(EmployeeRecord::getId);
    }

    @Transactional(readOnly = true)
    public List<RecentEmployeeRecordDto> getRecentByEmployeeId(Long employeeId, int size) {
        return employeeRecordRepository.findRecentByEmployeeId(employeeId, size);
    }

    @Transactional(readOnly = true)
    /**
     * The month's kartoni, live ones by default.
     *
     * <p>{@code onlyArchived} switches the list to the withdrawn ones instead of
     * adding them: a withdrawn karton beside a live one in the same table would
     * read as a duplicate of the same worker's month. It is the view the restore
     * action is reached from.
     */
    public Page<EmployeeRecordListRow> getEmployeeRecordsByYearAndMonth(int year, int month, String globalSearch,
                                                                        boolean onlyArchived, Pageable pageable){
        OffsetDateTime start = YearMonth.of(year, month).atDay(1).atStartOfDay().atOffset(ZoneOffset.UTC);
        OffsetDateTime end = start.plusMonths(1);

        Page<EmployeeRecordInfo> page = employeeRecordRepository.findMonthlyRecords(start, end, globalSearch, onlyArchived, pageable);

        // The page's last shifts in ONE second query, not one per row: the list
        // glances at each karton's tail without opening any of them.
        List<Long> recordIds = page.getContent().stream()
                .map(EmployeeRecordInfo::getId)
                .filter(Objects::nonNull)
                .toList();
        Map<Long, List<EmployeeRecordListRow.ShiftGlance>> shiftsByRecord = recordIds.isEmpty()
                ? Map.of()
                : employeeRecordRepository.findRecentShiftsForRecords(recordIds).stream()
                        .collect(Collectors.groupingBy(
                                EmployeeRecordShiftGlance::getEmployeeRecordId,
                                Collectors.mapping(EmployeeRecordListRow.ShiftGlance::of, Collectors.toList())));

        return page.map(info -> EmployeeRecordListRow.of(
                info,
                shiftsByRecord.getOrDefault(info.getId(), List.of())));
    }

    @Transactional
    public EmployeeRecordCreateResponse createEmployeeRecordsForMonth(int year, int month) {
        LocalDate monthStart = YearMonth.of(year, month).atDay(1);
        int created = 0;
        List<Long> employeeRecordIds = new ArrayList<>();
        List<Long> employeeIds = new ArrayList<>();

        List<Employee> employees = employeeRepository.findAllByActiveTrueAndArchivedAtIsNull();
        for (Employee employee : employees) {
            /*
             * Deliberately NOT filtered on archived_at: a withdrawn karton still
             * occupies (employee_id, start_date), so treating it as absent would
             * send this straight into the unique constraint. A month whose karton
             * was taken back is reopened by RESTORING it, not by creating a
             * second one — which is also why countActiveWithoutRecord keeps
             * counting the worker as having one.
             */
            if (employeeRecordRepository.findByEmployeeIdAndStartDate(employee.getId(), monthStart).isPresent()) {
                continue;
            }

            EmployeeRecord createdRecord = createMonthlyRecord(employee.getId(), monthStart);
            employeeRecordIds.add(createdRecord.getId());
            employeeIds.add(employee.getId());
            created++;
        }

        /*
         * The init event carries EVERY karton of the month, not only the ones
         * this call created. A karton can exist before "Kreiraj kartone" runs —
         * entering a shift (or a leave period) auto-creates it — and such a
         * karton was skipped above, so listing only the new ids would leave it
         * without a monthly report or payroll item forever. Every init phase
         * skips what already exists, so re-listing the initialised ones costs a
         * lookup and writes nothing.
         */
        List<Long> allRecordIds = employeeRecordRepository.findAllByStartDate(monthStart)
                .stream().map(EmployeeRecord::getId).toList();
        if (!allRecordIds.isEmpty()) {
            publishInitEvent(year, month, allRecordIds);
        }

        return new EmployeeRecordCreateResponse(year, month, created, employeeRecordIds, employeeIds);
    }

    private void publishInitEvent(int year, int month, List<Long> employeeRecordIds) {
        Long userId = currentUserService.getCurrentUserId();
        eventPublisher.publishEvent(new PayrollMonthInitEvent(year, month, employeeRecordIds, userId));
    }


    // ── The year view ────────────────────────────────────────────────────────

    /** How many of the caller's recently opened kartoni each month lists. */
    private static final int RECENT_PER_MONTH = 3;

    /** The widest year the view will ask for; anything else is a typo, not a year. */
    private static final int MIN_YEAR = 2000;
    private static final int MAX_YEAR = 2100;

    /**
     * A whole year of kartoni in one answer — see {@link EmployeeRecordYearOverview}.
     *
     * <p>Two bounded queries: the twelve totals, and the caller's own recent
     * kartoni ranked per month. Months the year does not hold are filled in as
     * empty so the screen always receives twelve.
     */
    @Transactional(readOnly = true)
    public EmployeeRecordYearOverview getYearOverview(int year) {
        requireSensibleYear(year);
        LocalDate yearStart = LocalDate.of(year, 1, 1);
        LocalDate yearEnd = yearStart.plusYears(1);

        Map<Integer, EmployeeRecordMonthAggregate> totals = new HashMap<>();
        for (EmployeeRecordMonthAggregate row : employeeRecordRepository.aggregateMonthsOfYear(yearStart, yearEnd)) {
            totals.put(row.getMonth(), row);
        }

        Map<Integer, List<EmployeeRecordYearOverview.RecentRecord>> recent = new HashMap<>();
        Long userId = currentUserService.getCurrentUserId();
        if (userId != null) {
            for (EmployeeRecordRecentDto row : employeeRecordRepository
                    .findRecentPerMonthForUser(userId, yearStart, yearEnd, RECENT_PER_MONTH)) {
                recent.computeIfAbsent(row.getMonth(), m -> new ArrayList<>())
                        .add(new EmployeeRecordYearOverview.RecentRecord(
                                row.getEmployeeRecordId(), row.getEmployeeId(), row.getEmployeeName(), row.getUpdateTime()));
            }
        }

        List<EmployeeRecordYearOverview.MonthOverview> months = new ArrayList<>(12);
        for (int month = 1; month <= 12; month++) {
            EmployeeRecordMonthAggregate t = totals.get(month);
            List<EmployeeRecordYearOverview.RecentRecord> r = List.copyOf(recent.getOrDefault(month, List.of()));
            months.add(t == null
                    ? new EmployeeRecordYearOverview.MonthOverview(month, 0, 0, 0, null, null, r)
                    : new EmployeeRecordYearOverview.MonthOverview(
                            month,
                            t.getRecordCount(),
                            t.getEmployeeCount(),
                            t.getTotalShiftMinutes(),
                            t.getAvgPerformanceRate(),
                            t.getLastActivityAt(),
                            r));
        }
        return new EmployeeRecordYearOverview(year, months);
    }

    /**
     * The kartoni of one year found by a fragment of a worker's name or number.
     *
     * <p>Empty for a blank fragment rather than everything: the search box is a
     * way in, not a listing. The size is capped so a client cannot turn it into
     * one either.
     */
    @Transactional(readOnly = true)
    public List<EmployeeRecordSearchHit> searchInYear(int year, String query, int size) {
        requireSensibleYear(year);
        String fragment = query == null ? "" : query.strip();
        if (fragment.isEmpty()) {
            return List.of();
        }
        LocalDate yearStart = LocalDate.of(year, 1, 1);
        return employeeRecordRepository.searchInYear(
                yearStart, yearStart.plusYears(1), LikePattern.contains(fragment), Math.max(1, Math.min(size, 25)));
    }

    /** Widest list of missing workers a caller may ask for in one answer. */
    private static final int MAX_MISSING_ROWS = 200;

    /**
     * The active workers a month has no karton for.
     *
     * <p>Two bounded queries against one definition: the count, which is what
     * the month screen states and exactly what the create button would write,
     * and a capped list of who they are. A month nobody has created kartoni for
     * yet would otherwise answer with the whole register.
     *
     * <p>{@code globalSearch} is the month list's own search, applied here too,
     * so a search never leaves rows on screen that do not match it.
     */
    @Transactional(readOnly = true)
    public EmployeeRecordMissing getEmployeesWithoutRecord(int year, int month, String globalSearch, int limit) {
        requireSensibleYear(year);
        LocalDate monthStart = YearMonth.of(year, month).atDay(1);

        String fragment = globalSearch == null ? "" : globalSearch.strip();
        String pattern = fragment.isEmpty() ? "%" : LikePattern.contains(fragment);

        long total = employeeRecordRepository.countActiveWithoutRecord(monthStart, pattern);
        List<EmployeeWithoutRecord> rows = total == 0
                ? List.of()
                : employeeRecordRepository.findActiveWithoutRecord(
                        monthStart, pattern, Math.max(1, Math.min(limit, MAX_MISSING_ROWS)));

        return new EmployeeRecordMissing(year, month, total, rows);
    }

    private static void requireSensibleYear(int year) {
        if (year < MIN_YEAR || year > MAX_YEAR) {
            throw new IllegalArgumentException("Godina mora biti između " + MIN_YEAR + " i " + MAX_YEAR + " (uneto: " + year + ").");
        }
    }
}
