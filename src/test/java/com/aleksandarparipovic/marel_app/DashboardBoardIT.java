package com.aleksandarparipovic.marel_app;

import com.aleksandarparipovic.marel_app.dashboard.board.CatalogHealthQueryRepository;
import com.aleksandarparipovic.marel_app.dashboard.board.DayBoardService;
import com.aleksandarparipovic.marel_app.dashboard.board.OrdersBoardService;
import com.aleksandarparipovic.marel_app.dashboard.board.ShiftGapService;
import com.aleksandarparipovic.marel_app.dashboard.board.dto.ShiftGaps;
import com.aleksandarparipovic.marel_app.support.AbstractIntegrationTest;
import com.aleksandarparipovic.marel_app.support.PayrollScenarioFixture;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityNotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The control board's own reads: hand-written SQL, so each is proved against the
 * real schema, and the holes in a shift against the owner's own example.
 */
@Transactional
class DashboardBoardIT extends AbstractIntegrationTest {

    @Autowired private ShiftGapService gaps;
    @Autowired private DayBoardService dayBoard;
    @Autowired private OrdersBoardService orders;
    @Autowired private CatalogHealthQueryRepository catalog;
    @Autowired private PayrollScenarioFixture fixture;
    @Autowired private EntityManager entityManager;
    @Autowired private JdbcTemplate jdbc;

    /** A past day, so "time that has not come yet" plays no part. */
    private static final LocalDate DAY = LocalDate.now().minusDays(3);

    private Long employee;
    private Long category;
    private Long user;
    private Long operation;
    private Long product;
    private Long shiftType;

    @BeforeEach
    void seed() {
        var scenario = fixture.scenario().build();
        entityManager.flush();
        employee = scenario.employee().getId();
        category = scenario.workCategory().getId();
        user = jdbc.queryForObject("SELECT id FROM users ORDER BY id LIMIT 1", Long.class);
        product = jdbc.queryForObject("""
                INSERT INTO products (product_name, product_code, created_at)
                VALUES ('IT tabla proizvod', 'IT-TABLA', now() - interval '400 days') RETURNING id""", Long.class);
        operation = jdbc.queryForObject("""
                INSERT INTO operations (product_id, op_name, norm_required, work_code_category_id, created_at)
                VALUES (?, 'IT tabla operacija', false, ?, now() - interval '400 days') RETURNING id""",
                Long.class, product, category);
        shiftType = jdbc.queryForObject("""
                INSERT INTO shifts (shift_code, name, start_time, end_time)
                VALUES ('ITT', 'IT smena', '06:00', '14:00') RETURNING id""", Long.class);
    }

    private static OffsetDateTime at(LocalDate day, String time) {
        return day.atTime(LocalTime.parse(time)).atZone(ZoneId.systemDefault()).toOffsetDateTime();
    }

    private Long shift(LocalDate day) {
        return jdbc.queryForObject("""
                INSERT INTO work_shifts (employee_id, shift_id, supervisor_id, start_at, end_at, work_date)
                VALUES (?, ?, ?, ?, ?, ?) RETURNING id""",
                Long.class, employee, shiftType, user, at(day, "06:00"), at(day, "14:00"), day);
    }

    private Long log(Long shift, LocalDate day, String from, String to) {
        return jdbc.queryForObject("""
                INSERT INTO work_logs (work_shift_id, operation_id, work_code_category_id, start_at, end_at, quantity)
                VALUES (?, ?, ?, ?, ?, 10) RETURNING id""",
                Long.class, shift, operation, category, at(day, from), at(day, to));
    }

    private ShiftGaps.ShiftRow row(Long shift) {
        return gaps.day(DAY).shifts().stream()
                .filter(r -> r.workShiftId().equals(shift)).findFirst().orElse(null);
    }

    private static List<String> times(ShiftGaps.ShiftRow row) {
        return row.gaps().stream()
                .map(g -> g.startAt().atZoneSameInstant(ZoneId.systemDefault()).toLocalTime()
                        + "-" + g.endAt().atZoneSameInstant(ZoneId.systemDefault()).toLocalTime())
                .toList();
    }

    @Test
    @DisplayName("shift 6-14 with work 7-11 and 12-13:30 has holes 6-7, 11-12 and 13:30-14")
    void theOwnersExample() {
        Long shift = shift(DAY);
        log(shift, DAY, "07:00", "11:00");
        log(shift, DAY, "12:00", "13:30");

        assertThat(times(row(shift))).containsExactly("06:00-07:00", "11:00-12:00", "13:30-14:00");
        assertThat(row(shift).segments()).hasSize(2);
    }

    @Test
    @DisplayName("overlapping work covers its time once, and a fully entered shift is not listed")
    void overlappingWorkCountsOnce() {
        Long shift = shift(DAY);
        log(shift, DAY, "06:00", "12:00");
        log(shift, DAY, "10:00", "13:00");
        assertThat(times(row(shift))).containsExactly("13:00-14:00");

        log(shift, DAY, "13:00", "14:00");
        assertThat(row(shift)).isNull();
    }

    @Test
    @DisplayName("an absence covers its time; one without hours covers the whole shift")
    void absencesCover() {
        Long shift = shift(DAY);
        log(shift, DAY, "06:00", "10:00");
        jdbc.update("""
                INSERT INTO absence_records (employee_id, work_shift_id, work_code_category_id, absence_minutes,
                                             norm_multiplier_snapshot, paid_minutes)
                VALUES (?, ?, ?, 240, 1, 0)""", employee, shift, category);
        assertThat(row(shift)).isNull();
    }

    @Test
    @DisplayName("a reviewed hole stops counting, comes back when withdrawn, and a grown one reports the new part")
    void reviewing() {
        Long shift = shift(DAY);
        Long first = log(shift, DAY, "06:00", "11:00");
        log(shift, DAY, "12:00", "14:00");

        List<Long> ids = gaps.review(List.of(
                new ShiftGaps.ReviewItem(shift, at(DAY, "11:00"), at(DAY, "12:00"))), user);
        assertThat(row(shift).gaps()).isEmpty();
        assertThat(row(shift).reviewed()).singleElement()
                .satisfies(r -> assertThat(r.reviewedByName()).isNotBlank());

        jdbc.update("UPDATE work_logs SET end_at = ? WHERE id = ?", at(DAY, "10:00"), first);
        assertThat(times(row(shift))).containsExactly("10:00-11:00");

        jdbc.update("UPDATE work_logs SET end_at = ? WHERE id = ?", at(DAY, "11:00"), first);
        gaps.withdraw(ids, user);
        assertThat(times(row(shift))).containsExactly("11:00-12:00");
        assertThat(jdbc.queryForObject("SELECT withdrawn_by FROM work_shift_gap_reviews WHERE id = ?",
                Long.class, ids.getFirst())).isEqualTo(user);
    }

    @Test
    @DisplayName("a hole outside its shift cannot be reviewed")
    void reviewMustLieInTheShift() {
        Long shift = shift(DAY);
        assertThatThrownBy(() -> gaps.review(List.of(
                new ShiftGaps.ReviewItem(shift, at(DAY, "05:00"), at(DAY, "07:00"))), user))
                .isInstanceOf(EntityNotFoundException.class);
    }

    @Test
    @DisplayName("time that has not come yet is not a hole")
    void theFutureIsNotAHole() {
        LocalDate tomorrow = LocalDate.now().plusDays(1);
        shift(tomorrow);
        assertThat(gaps.day(tomorrow).openGaps()).isZero();
    }

    @Test
    @DisplayName("the earlier list names an untouched shift as a whole-shift hole")
    void earlierList() {
        Long shift = shift(DAY);
        var earlier = gaps.earlier(LocalDate.now(), 200);
        assertThat(earlier.total()).isGreaterThanOrEqualTo(1);
        assertThat(earlier.rows()).anySatisfy(r -> {
            assertThat(r.workShiftId()).isEqualTo(shift);
            assertThat(r.wholeShift()).isTrue();
            assertThat(r.minutes()).isEqualTo(480);
        });
    }

    @Test
    @DisplayName("the agenda joins a leave period into one span and counts who is away today")
    void agenda() {
        LocalDate today = LocalDate.now();
        jdbc.update("""
                INSERT INTO employee_leave_periods (employee_id, work_code_category_id, date_from, date_to)
                VALUES (?, ?, ?, ?)""", employee, category, today.minusDays(2), today.plusDays(4));

        var agenda = dayBoard.agenda(today);
        assertThat(agenda.absentToday()).isGreaterThanOrEqualTo(1);
        assertThat(agenda.absences()).filteredOn(s -> s.employeeId().equals(employee)).singleElement()
                .satisfies(s -> {
                    assertThat(s.from()).isEqualTo(today);
                    assertThat(s.to()).isEqualTo(today.plusDays(4));
                });
    }

    @Test
    @DisplayName("the payroll month puts every worker in exactly one place")
    void payrollMonth() {
        var month = dayBoard.payrollMonth(LocalDate.now());
        assertThat(month.sent() + month.approved() + month.readyToApprove() + month.incomplete())
                .isEqualTo(month.employees());
    }

    @Test
    @DisplayName("an old product nobody works on is unused and incomplete; the threshold is the setting's")
    void catalogue() {
        var health = catalog.load(LocalDate.now());
        assertThat(health.unusedProductDays()).isEqualTo(90);
        assertThat(health.unusedOperationDays()).isEqualTo(60);
        assertThat(health.unusedProducts().rows()).anyMatch(p -> p.id().equals(product) && p.days() == null);
        assertThat(health.unusedOperations().rows()).anyMatch(o -> o.id().equals(operation));
        assertThat(health.incomplete().rows()).anySatisfy(p -> {
            assertThat(p.id()).isEqualTo(product);
            assertThat(p.missingFamily()).isTrue();
            assertThat(p.missingOperations()).isFalse();
            assertThat(p.operationsWithoutNorm()).isEqualTo(1);
        });

        jdbc.update("UPDATE app_settings SET setting_value_numeric = 500 WHERE setting_key LIKE 'dashboard_unused_%'");
        assertThat(catalog.load(LocalDate.now()).unusedProducts().rows())
                .noneMatch(p -> p.id().equals(product));
    }

    @Test
    @DisplayName("the orders board carries an open order, its owner, and a delivered one by its delivery day")
    void ordersBoard() {
        Long open = jdbc.queryForObject("""
                INSERT INTO production_orders (code, name, user_id) VALUES ('IT-TABLA-1', 'Otvoren', ?) RETURNING id""",
                Long.class, user);
        Long delivered = jdbc.queryForObject("""
                INSERT INTO production_orders (code, name, status, delivered_at)
                VALUES ('IT-TABLA-2', 'Isporučen', 'DELIVERED', now() - interval '2 days') RETURNING id""", Long.class);
        Long old = jdbc.queryForObject("""
                INSERT INTO production_orders (code, name, status, delivered_at)
                VALUES ('IT-TABLA-3', 'Davno isporučen', 'DELIVERED', now() - interval '90 days') RETURNING id""",
                Long.class);
        // A later correction must not make it look freshly delivered.
        jdbc.update("UPDATE production_orders SET note = 'ispravka' WHERE id = ?", old);

        var board = orders.load(user);
        assertThat(board.orders()).filteredOn(o -> o.id().equals(open)).singleElement().satisfies(o -> {
            assertThat(o.mine()).isTrue();
            assertThat(o.percent()).isNull();
            assertThat(o.scopeState().name()).isEqualTo("NONE");
        });
        assertThat(board.delivered().rows()).anyMatch(d -> d.id().equals(delivered))
                .noneMatch(d -> "PRODUCTION".equals(d.kind()) && d.id().equals(old));
        assertThat(orders.answers(user).rows()).isNotNull();
    }
}
