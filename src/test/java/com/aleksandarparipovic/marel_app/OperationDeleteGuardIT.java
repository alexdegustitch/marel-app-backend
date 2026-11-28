package com.aleksandarparipovic.marel_app;

import com.aleksandarparipovic.marel_app.common.ConflictException;
import com.aleksandarparipovic.marel_app.operation.Operation;
import com.aleksandarparipovic.marel_app.operation.OperationDeletionService;
import com.aleksandarparipovic.marel_app.operation.dto.OperationDeletionDtos.OperationBulkResult;
import com.aleksandarparipovic.marel_app.operation.dto.OperationDeletionDtos.OperationDeletePreview;
import com.aleksandarparipovic.marel_app.operation.repository.OperationRepository;
import com.aleksandarparipovic.marel_app.product.Product;
import com.aleksandarparipovic.marel_app.role.RoleRepository;
import com.aleksandarparipovic.marel_app.support.AbstractIntegrationTest;
import com.aleksandarparipovic.marel_app.support.PayrollScenarioFixture;
import com.aleksandarparipovic.marel_app.user.UserService;
import com.aleksandarparipovic.marel_app.user.dto.UserDto;
import com.aleksandarparipovic.marel_app.work_shift.WorkShift;
import jakarta.persistence.EntityManager;
import org.assertj.core.api.InstanceOfAssertFactories;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The line between archiving an operation and deleting one.
 *
 * <p>WHY THIS EXISTS. The guard is the whole feature: a delete that slipped
 * past it would take a norm — and with it the basis somebody's pay was
 * calculated against — out of the database, and the failure would surface
 * months later as a karton that cannot explain its own numbers. The foreign
 * keys would refuse such a delete anyway, but as a 500 with a constraint name
 * on it; these tests pin the refusal where it is readable, BEFORE the attempt.
 *
 * <p>The happy path matters for the same reason in the other direction: an
 * operation nobody ever worked must actually disappear, taking the rows that
 * only describe it — its norm versions, its own field history — with it. Those
 * are {@code CASCADE} and {@code RESTRICT} respectively, so "it deletes" is not
 * something the schema says on its own.
 */
@Transactional
class OperationDeleteGuardIT extends AbstractIntegrationTest {

    private static final AtomicInteger COUNTER = new AtomicInteger();

    @Autowired private OperationDeletionService deletionService;
    @Autowired private OperationRepository operationRepository;
    @Autowired private PayrollScenarioFixture fixture;
    @Autowired private EntityManager entityManager;
    @Autowired private UserService userService;
    @Autowired private RoleRepository roleRepository;

    @Test
    @DisplayName("an operation nobody ever worked is deletable, and its norm history goes with it")
    void unusedOperationIsDeleted() {
        PayrollScenarioFixture.Scenario scenario = fixture.scenario().build();
        Operation operation = fixture.operation(scenario.workCategory(), 40);
        Long id = operation.getId();
        insertNormVersion(id);

        OperationDeletePreview preview = deletionService.preview(id);
        assertThat(preview.deletable()).isTrue();
        assertThat(preview.blockers()).isEmpty();
        // Said out loud on the dialog, because it is not obvious from "obriši".
        assertThat(preview.normVersions()).isEqualTo(1);

        deletionService.delete(id);
        entityManager.flush();

        assertThat(operationRepository.findById(id)).isEmpty();
        assertThat(count("SELECT count(*) FROM operation_norm_versions WHERE operation_id = :id", id))
                .isZero();
        assertThat(count("SELECT count(*) FROM operations_history WHERE operation_id = :id", id))
                .isZero();
    }

    @Test
    @DisplayName("an operation entered on a karton refuses deletion and says so in Serbian")
    void workLoggedOperationIsRefused() {
        PayrollScenarioFixture.Scenario scenario = fixture.scenario().build();
        WorkShift shift = fixture.workShift(scenario.employee(), LocalDate.now(), 6, 480);
        Operation operation = fixture.operation(scenario.workCategory(), 40);
        fixture.workLog(shift, operation, scenario.workCategory(), 60, 120, 48);

        OperationDeletePreview preview = deletionService.preview(operation.getId());

        assertThat(preview.deletable()).isFalse();
        // The sentence is printed straight onto the dialog, so it IS the assertion.
        assertThat(preview.blockers())
                .singleElement(InstanceOfAssertFactories.STRING)
                .contains("kartone");

        assertThatThrownBy(() -> deletionService.delete(operation.getId()))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("ne može obrisati")
                // The way out is named once, on the refusal itself.
                .hasMessageContaining("Arhivirajte je");

        // Refused means untouched, not half-deleted.
        assertThat(operationRepository.findById(operation.getId())).isPresent();
    }

    @Test
    @DisplayName("an operation used in a product's manufacturing time refuses deletion")
    void manufacturingTimeOperationIsRefused() {
        PayrollScenarioFixture.Scenario scenario = fixture.scenario().build();
        Product product = fixture.product("IT-MT-Product");
        Operation operation = fixture.operation(product, scenario.workCategory(), 40);

        Long timeId = insertManufacturingTime(product.getId(), product.getProductName());
        insertManufacturingTimeOperation(timeId, operation.getId(), operation.getOpName());

        OperationDeletePreview preview = deletionService.preview(operation.getId());

        assertThat(preview.deletable()).isFalse();
        assertThat(preview.blockers())
                .singleElement(InstanceOfAssertFactories.STRING)
                .contains("vremenu izrade");
    }

    @Test
    @DisplayName("a batch deletes what it may and names what it refused, instead of failing whole")
    void bulkDeleteIsPerOperation() {
        PayrollScenarioFixture.Scenario scenario = fixture.scenario().build();
        WorkShift shift = fixture.workShift(scenario.employee(), LocalDate.now(), 6, 480);

        Operation free = fixture.operation(scenario.workCategory(), 40);
        Operation worked = fixture.operation(scenario.workCategory(), 40);
        fixture.workLog(shift, worked, scenario.workCategory(), 60, 120, 48);

        List<OperationBulkResult> results =
                deletionService.deleteMany(List.of(free.getId(), worked.getId()));

        assertThat(results).hasSize(2);
        assertThat(results).filteredOn(OperationBulkResult::ok)
                .singleElement()
                .extracting(OperationBulkResult::operationId)
                .isEqualTo(free.getId());

        OperationBulkResult refused =
                results.stream().filter(result -> !result.ok()).findFirst().orElseThrow();
        assertThat(refused.operationId()).isEqualTo(worked.getId());
        // The name is read BEFORE the attempt, so a refusal is still labelled.
        assertThat(refused.operationName()).isEqualTo(worked.getOpName());
        assertThat(refused.error()).contains("kartone");

        assertThat(operationRepository.findById(free.getId())).isEmpty();
        assertThat(operationRepository.findById(worked.getId())).isPresent();
    }

    // ── Helpers ──────────────────────────────────────────────────────────────
    // Written as SQL rather than through a service: what is guarded here is a
    // ROW in these tables, and the fixture has no builder for any of them.

    private void insertNormVersion(Long operationId) {
        entityManager.createNativeQuery("""
                INSERT INTO operation_norm_versions (operation_id, min_norm, units_per_product, is_current)
                VALUES (:operationId, 40, 1, true)
                """)
                .setParameter("operationId", operationId)
                .executeUpdate();
    }

    private Long insertManufacturingTime(Long productId, String productName) {
        Number id = (Number) entityManager.createNativeQuery("""
                INSERT INTO product_manufacturing_times
                    (user_id, product_id, product_name, date_of_issue, title)
                VALUES (:userId, :productId, :productName, current_date, 'IT')
                RETURNING id
                """)
                .setParameter("userId", anAccountId())
                .setParameter("productId", productId)
                .setParameter("productName", productName)
                .getSingleResult();
        return id.longValue();
    }

    private void insertManufacturingTimeOperation(Long timeId, Long operationId, String name) {
        entityManager.createNativeQuery("""
                INSERT INTO product_manufacturing_time_operations
                    (product_manufacturing_time_id, operation_id, operation_name)
                VALUES (:timeId, :operationId, :name)
                """)
                .setParameter("timeId", timeId)
                .setParameter("operationId", operationId)
                .setParameter("name", name)
                .executeUpdate();
    }

    /** A manufacturing time belongs to whoever issued it; which account is irrelevant here. */
    private Long anAccountId() {
        int n = COUNTER.incrementAndGet();
        String role = roleRepository.findAll().getFirst().getRoleName();
        UserDto created = userService.create(
                "it-del" + n, "Lozinka123!", "it-del" + n + "@marel.rs",
                "Petar", "Petrović" + n, null, role);
        return created.getId();
    }

    private long count(String sql, Long id) {
        Number result = (Number) entityManager.createNativeQuery(sql)
                .setParameter("id", id)
                .getSingleResult();
        return result == null ? 0L : result.longValue();
    }
}
