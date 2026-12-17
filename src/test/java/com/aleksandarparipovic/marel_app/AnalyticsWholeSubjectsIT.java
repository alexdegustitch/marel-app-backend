package com.aleksandarparipovic.marel_app;

import com.aleksandarparipovic.marel_app.analytics.dto.AnalyticsFilterRequest;
import com.aleksandarparipovic.marel_app.analytics.dto.AnalyticsOverviewDto;
import com.aleksandarparipovic.marel_app.analytics.dto.AnalyticsPageDto;
import com.aleksandarparipovic.marel_app.analytics.dto.EmployeeProductOperationDto;
import com.aleksandarparipovic.marel_app.analytics.dto.ProductDateOperationEmployeeDto;
import com.aleksandarparipovic.marel_app.analytics.dto.ProductOperationSummaryDto;
import com.aleksandarparipovic.marel_app.analytics.repository.AnalyticsQueryRepository;
import com.aleksandarparipovic.marel_app.employee.Employee;
import com.aleksandarparipovic.marel_app.operation.Operation;
import com.aleksandarparipovic.marel_app.product.Product;
import com.aleksandarparipovic.marel_app.support.AbstractIntegrationTest;
import com.aleksandarparipovic.marel_app.support.PayrollScenarioFixture;
import com.aleksandarparipovic.marel_app.work_log.WorkLog;
import com.aleksandarparipovic.marel_app.work_shift.WorkShift;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The analytics pages rank and bound whole workers, products and days.
 *
 * <p>The slow worker below is built so that the wrong answers are visible: 300 minutes at 70 %
 * and 60 at 130 % make 80 %, while averaging the two rows would make 100 %.
 */
@Transactional
class AnalyticsWholeSubjectsIT extends AbstractIntegrationTest {

    @Autowired private AnalyticsQueryRepository repository;
    @Autowired private PayrollScenarioFixture fixture;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private WebApplicationContext context;

    private static final LocalDate DAY_1 = LocalDate.of(2026, 6, 1);
    private static final LocalDate DAY_2 = LocalDate.of(2026, 6, 2);

    private Employee slow;
    private Employee steady;
    private Product first;
    private Product second;
    private PayrollScenarioFixture.Scenario scenario;
    private Operation firstOperation;

    @BeforeEach
    void seed() {
        scenario = fixture.scenario().build();
        slow = scenario.employee();
        steady = fixture.scenario().inRun(scenario.payrollRun()).build().employee();
        first = fixture.product("IT-Subjects-A");
        second = fixture.product("IT-Subjects-B");
        firstOperation = fixture.operation(first, scenario.workCategory(), 40);
        Operation secondOperation = fixture.operation(second, scenario.workCategory(), 40);

        WorkShift slowShift = fixture.workShift(slow, DAY_1, 6, 480);
        work(slowShift, firstOperation, first, 0, 300, 500, 20, "70");
        work(slowShift, secondOperation, second, 300, 60, 100, 0, "130");

        WorkShift steadyShift = fixture.workShift(steady, DAY_2, 6, 480);
        work(steadyShift, firstOperation, first, 0, 120, 200, 0, "95");
        work(steadyShift, secondOperation, second, 120, 120, 200, 0, "95");
    }

    @Test
    @DisplayName("workers are ranked by their own duration-weighted total, each arriving whole")
    void ranksWorkers() {
        AnalyticsFilterRequest filter = wholeSubjects();
        filter.setGroupByEmployee(true);
        filter.setSortBy("avgPerformancePct");
        filter.setSortDir("ASC");
        filter.setSize(1);

        AnalyticsPageDto<EmployeeProductOperationDto> page = repository.findEmployeeEfficiencyPage(filter);

        assertThat(page.page().totalElements()).isEqualTo(2);
        assertThat(page.content()).hasSize(2)
                .allMatch(row -> row.getEmployeeId().equals(slow.getId()));

        filter.setPage(1);
        assertThat(repository.findEmployeeEfficiencyPage(filter).content()).hasSize(2)
                .allMatch(row -> row.getEmployeeId().equals(steady.getId()));
    }

    @Test
    @DisplayName("a bound is measured against the worker, and brings all of the worker's rows")
    void boundsWorkers() {
        AnalyticsFilterRequest filter = wholeSubjects();
        filter.setGroupByEmployee(true);
        filter.setMinPerformancePct(new BigDecimal("80"));
        filter.setMaxPerformancePct(new BigDecimal("89.999999"));

        AnalyticsPageDto<EmployeeProductOperationDto> page = repository.findEmployeeEfficiencyPage(filter);

        // Neither of the two rows (70 % and 130 %) is within the bounds; the worker's 80 % is.
        assertThat(page.page().totalElements()).isEqualTo(1);
        assertThat(page.content()).hasSize(2).allMatch(row -> row.getEmployeeId().equals(slow.getId()));
    }

    @Test
    @DisplayName("products and days are ranked the same way")
    void ranksProductsAndDays() {
        AnalyticsFilterRequest products = wholeSubjects();
        products.setGroupByProduct(true);
        products.setSortBy("sumQuantity");
        products.setSortDir("DESC");
        assertThat(repository.findProductOperationSummaryPage(products).content())
                .extracting(ProductOperationSummaryDto::getProductId)
                .containsExactly(first.getId(), second.getId());

        AnalyticsFilterRequest days = wholeSubjects();
        days.setGroupByDate(true);
        days.setSortBy("avgPerformancePct");
        days.setSortDir("DESC");
        assertThat(repository.findDateTreePage(days).content())
                .extracting(ProductDateOperationEmployeeDto::getWorkDate)
                .containsExactly(DAY_2, DAY_2, DAY_1, DAY_1);
    }

    @Test
    @DisplayName("the overview adds up the table and counts workers on the scale, whatever the bounds")
    void overviewOfWorkers() {
        AnalyticsFilterRequest filter = scoped();
        filter.setSubject("employees");
        filter.setMinPerformancePct(new BigDecimal("500"));

        AnalyticsOverviewDto overview = repository.findOverview(filter);

        assertThat(overview.subjects()).isEqualTo(2);
        assertThat(overview.withoutRate()).isZero();
        assertThat(overview.totals().sumQuantity()).isEqualTo(1000);
        assertThat(overview.totals().sumScrap()).isEqualTo(20);
        assertThat(overview.totals().sumDurationMin()).isEqualTo(600);
        // (70*300 + 130*60 + 95*240) / 600
        assertThat(overview.totals().avgPerformancePct()).isEqualByComparingTo("86");
        assertThat(overview.totals().avgPerHour()).isEqualByComparingTo("100");
        assertThat(overview.scale()).extracting(AnalyticsOverviewDto.ScaleBin::from).containsExactly(80, 94);
        assertThat(overview.days()).isEmpty();
    }

    @Test
    @DisplayName("the days are told one by one, and in months once they are too many")
    void overviewOfDays() {
        AnalyticsFilterRequest filter = scoped();
        filter.setSubject("days");

        assertThat(repository.findOverview(filter).days()).extracting(AnalyticsOverviewDto.DayPoint::date)
                .containsExactly("2026-06-01", "2026-06-02");

        for (int i = 2; i < 63; i++) {
            WorkShift shift = fixture.workShift(steady, DAY_1.plusDays(i), 6, 480);
            work(shift, firstOperation, first, 0, 60, 10, 0, "100");
        }
        AnalyticsOverviewDto overview = repository.findOverview(filter);
        assertThat(overview.subjects()).isEqualTo(63);
        assertThat(overview.days()).extracting(AnalyticsOverviewDto.DayPoint::date)
                .containsExactly("2026-06", "2026-07", "2026-08");
        assertThat(overview.days().stream().mapToLong(AnalyticsOverviewDto.DayPoint::sumDurationMin).sum())
                .isEqualTo(overview.totals().sumDurationMin());
    }

    @Test
    @WithMockUser(roles = "production_coordinator")
    @DisplayName("over HTTP: the request the page sends, and the JSON it reads")
    void speaksThePagesLanguage() throws Exception {
        MockMvc mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        String products = "\"productIds\":[" + first.getId() + "," + second.getId() + "]";

        mvc.perform(post("/api/analytics/overview").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"months\":[\"2026-06-01\"],\"subject\":\"days\"," + products + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totals.sumQuantity").value(1000))
                .andExpect(jsonPath("$.totals.avgPerformancePct").value(86.0))
                .andExpect(jsonPath("$.days[0].date").value("2026-06-01"))
                .andExpect(jsonPath("$.scale").isEmpty());

        mvc.perform(post("/api/analytics/employee-efficiency").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"months\":[\"2026-06-01\"],\"sortBy\":\"avgPerformancePct\",\"sortDir\":\"DESC\","
                                + "\"groupByEmployee\":true,\"boundsLevel\":\"SUBJECT\",\"minPerformancePct\":90,"
                                + "\"maxPerformancePct\":100,\"page\":0,\"size\":40," + products + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].employeeId").value(steady.getId()))
                .andExpect(jsonPath("$.content[0].sumWeightedPerformance").isNumber());
    }

    @Test
    @WithMockUser(roles = "commercial")
    @DisplayName("the overview stays behind the analytics permission")
    void overviewIsGuarded() throws Exception {
        MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build()
                .perform(post("/api/analytics/overview").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
    }

    private AnalyticsFilterRequest scoped() {
        AnalyticsFilterRequest filter = new AnalyticsFilterRequest();
        filter.setProductIds(List.of(first.getId(), second.getId()));
        return filter;
    }

    private AnalyticsFilterRequest wholeSubjects() {
        AnalyticsFilterRequest filter = scoped();
        filter.setBoundsLevel("SUBJECT");
        return filter;
    }

    /** Written straight to the facts: the queries read them, the sync has its own tests. */
    private void work(WorkShift shift, Operation operation, Product product,
                      int offset, int minutes, int quantity, int scrap, String rate) {
        WorkLog log = fixture.workLog(shift, operation, scenario.workCategory(), offset, minutes, quantity);
        jdbc.update("""
                INSERT INTO work_log_facts (
                    work_log_id, work_shift_id, employee_id, operation_id, product_id,
                    shift_type_id, work_date, month_start, shift_code, operation_start_time,
                    product_name, operation_name, duration_min, quantity, scrap, approved_performance_rate)
                SELECT ?, ws.id, ws.employee_id, ?, ?, ws.shift_id, ws.work_date,
                       date_trunc('month', ws.work_date)::date, s.shift_code, s.start_time,
                       ?, ?, ?, ?, ?, ?
                FROM work_shifts ws JOIN shifts s ON s.id = ws.shift_id
                WHERE ws.id = ?
                """,
                log.getId(), operation.getId(), product.getId(), product.getProductName(), operation.getOpName(),
                minutes, quantity, scrap, new BigDecimal(rate), shift.getId());
    }
}
