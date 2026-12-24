package com.aleksandarparipovic.marel_app;

import com.aleksandarparipovic.marel_app.common.ConflictException;
import com.aleksandarparipovic.marel_app.operation.Operation;
import com.aleksandarparipovic.marel_app.operation.OperationDeletionService;
import com.aleksandarparipovic.marel_app.operation.dto.OperationDeletionDtos.OperationDeletePreview;
import com.aleksandarparipovic.marel_app.product.Product;
import com.aleksandarparipovic.marel_app.product.ProductDeletionService;
import com.aleksandarparipovic.marel_app.product.dto.ProductDeletePreview;
import com.aleksandarparipovic.marel_app.product.repository.ProductRepository;
import com.aleksandarparipovic.marel_app.support.AbstractIntegrationTest;
import com.aleksandarparipovic.marel_app.support.PayrollScenarioFixture;
import com.aleksandarparipovic.marel_app.work_shift.WorkShift;
import jakarta.persistence.EntityManager;
import org.assertj.core.api.InstanceOfAssertFactories;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Deleting a product: allowed ONLY when neither it nor any of its operations
 * was used anywhere.
 *
 * <p>The owner's words: a used product must never be deleted. Every place that
 * records use gets its own test here — a missed one would let a product with
 * history vanish, or (because the FK refuses) surface as a constraint error
 * instead of a readable sentence.
 */
@Transactional
class ProductDeleteGuardIT extends AbstractIntegrationTest {

    private static final AtomicInteger COUNTER = new AtomicInteger();

    @Autowired private ProductDeletionService deletionService;
    @Autowired private OperationDeletionService operationDeletionService;
    @Autowired private com.aleksandarparipovic.marel_app.operation.OperationService operationService;
    @Autowired private ProductRepository productRepository;
    @Autowired private PayrollScenarioFixture fixture;
    @Autowired private EntityManager entityManager;

    @Test
    @DisplayName("an unused product is deleted with everything that only describes it")
    void unusedProductIsDeletedWhole() {
        PayrollScenarioFixture.Scenario scenario = fixture.scenario().build();
        Product product = fixture.product("IT-DEL-P-" + COUNTER.incrementAndGet());
        Long id = product.getId();
        Operation first = fixture.operation(product, scenario.workCategory(), 40);
        Operation second = fixture.operation(product, scenario.workCategory(), 40);
        Long firstId = first.getId();
        Long secondId = second.getId();

        insertNormVersion(firstId);
        sql("UPDATE operations SET op_name = op_name || '-x' WHERE id = :id", firstId); // field history row
        sql("""
                INSERT INTO operation_dependencies (operation_id, required_operation_id, product_id)
                VALUES (:a, :b, :p)""", "a", secondId, "b", firstId, "p", id);
        Long groupId = insertReturning("""
                INSERT INTO operation_groups (product_id, name) VALUES (:p, 'IT grupa') RETURNING id""",
                "p", id);
        sql("UPDATE operations SET operation_group_id = :g WHERE id = :o", "g", groupId, "o", secondId);
        sql("INSERT INTO product_variants (product_id, signature) VALUES (:p, 'it-sig')", "p", id);
        sql("INSERT INTO product_substitutes (product_id, name, code) VALUES (:p, 'IT zamenski', :c)",
                "p", id, "c", "IT-ZAM-" + COUNTER.incrementAndGet());
        sql("INSERT INTO product_custom_attributes (product_id, name) VALUES (:p, 'IT atribut')", "p", id);
        Long customerId = insertReturning("INSERT INTO customers (name) VALUES (:n) RETURNING id",
                "n", "IT kupac " + COUNTER.incrementAndGet());
        sql("INSERT INTO customer_frequent_variants (customer_id, product_id, note) VALUES (:c, :p, 'x')",
                "c", customerId, "p", id);
        entityManager.flush();
        entityManager.clear();

        ProductDeletePreview preview = deletionService.preview(id);
        assertThat(preview.blockers()).isEmpty();
        assertThat(preview.deletable()).isTrue();
        assertThat(preview.operations()).isEqualTo(2);
        assertThat(preview.normVersions()).isEqualTo(1);
        assertThat(preview.variants()).isEqualTo(1);
        assertThat(preview.substitutes()).isEqualTo(1);
        assertThat(preview.customerFavourites()).isEqualTo(1);

        deletionService.delete(id);
        entityManager.flush();
        entityManager.clear();

        assertThat(productRepository.findById(id)).isEmpty();
        assertThat(count("SELECT count(*) FROM operations WHERE product_id = :id", id)).isZero();
        assertThat(count("SELECT count(*) FROM operation_norm_versions WHERE operation_id = :id", firstId)).isZero();
        assertThat(count("SELECT count(*) FROM operations_history WHERE operation_id = :id", firstId)).isZero();
        assertThat(count("SELECT count(*) FROM operation_dependencies WHERE product_id = :id", id)).isZero();
        assertThat(count("SELECT count(*) FROM operation_groups WHERE product_id = :id", id)).isZero();
        assertThat(count("SELECT count(*) FROM product_variants WHERE product_id = :id", id)).isZero();
        assertThat(count("SELECT count(*) FROM product_substitutes WHERE product_id = :id", id)).isZero();
        assertThat(count("SELECT count(*) FROM product_custom_attributes WHERE product_id = :id", id)).isZero();
    }

    @Test
    @DisplayName("an ARCHIVED unused product may be deleted too")
    void archivedUnusedProductIsDeleted() {
        PayrollScenarioFixture.Scenario scenario = fixture.scenario().build();
        Product product = fixture.product("IT-DEL-A-" + COUNTER.incrementAndGet());
        fixture.operation(product, scenario.workCategory(), 40);
        sql("UPDATE products SET is_active = false, archived_at = now() WHERE id = :id", product.getId());
        entityManager.flush();
        entityManager.clear();

        assertThat(deletionService.preview(product.getId()).deletable()).isTrue();
        deletionService.delete(product.getId());
        entityManager.flush();

        assertThat(productRepository.findById(product.getId())).isEmpty();
    }

    @Test
    @DisplayName("a product on a production order — even a cancelled one — is refused and stays whole")
    void productionOrderRefuses() {
        Product product = fixture.product("IT-DEL-PO-" + COUNTER.incrementAndGet());
        Long orderId = insertReturning("""
                INSERT INTO production_orders (code, name, status)
                VALUES (:c, 'IT nalog', 'CANCELLED') RETURNING id""",
                "c", "IT-DEL-" + COUNTER.incrementAndGet());
        sql("""
                INSERT INTO production_order_line_items (production_order_id, product_id, quantity)
                VALUES (:o, :p, 10)""", "o", orderId, "p", product.getId());

        assertRefused(product.getId(), "proizvodnim nalozima");
    }

    @Test
    @DisplayName("a product on a sample order is refused")
    void sampleOrderRefuses() {
        Product product = fixture.product("IT-DEL-SO-" + COUNTER.incrementAndGet());
        Long orderId = insertReturning("""
                INSERT INTO sample_orders (code, name, creation_date, deadline_date)
                VALUES (:c, 'IT uzorak', current_date, current_date) RETURNING id""",
                "c", "IT-UZ-" + COUNTER.incrementAndGet());
        sql("""
                INSERT INTO sample_order_line_items (sample_order_id, product_id, quantity, order_line)
                VALUES (:o, :p, 3, 1)""", "o", orderId, "p", product.getId());

        assertRefused(product.getId(), "uzorke");
    }

    @Test
    @DisplayName("a product whose operation is on a karton is refused")
    void workLogRefuses() {
        PayrollScenarioFixture.Scenario scenario = fixture.scenario().build();
        Product product = fixture.product("IT-DEL-WL-" + COUNTER.incrementAndGet());
        Operation operation = fixture.operation(product, scenario.workCategory(), 40);
        WorkShift shift = fixture.workShift(scenario.employee(), LocalDate.now(), 6, 480);
        fixture.workLog(shift, operation, scenario.workCategory(), 60, 120, 48);

        assertRefused(product.getId(), "kartone");
    }

    @Test
    @DisplayName("a product whose ARCHIVED operation is on an ARCHIVED shift is still refused")
    void archivedWorkStillRefuses() {
        PayrollScenarioFixture.Scenario scenario = fixture.scenario().build();
        Product product = fixture.product("IT-DEL-AWL-" + COUNTER.incrementAndGet());
        Operation operation = fixture.operation(product, scenario.workCategory(), 40);
        WorkShift shift = fixture.workShift(scenario.employee(), LocalDate.now(), 6, 480);
        fixture.workLog(shift, operation, scenario.workCategory(), 60, 120, 48);
        sql("UPDATE work_logs SET archived_at = now() WHERE operation_id = :id", operation.getId());
        sql("UPDATE operations SET is_active = false WHERE id = :id", operation.getId());

        assertRefused(product.getId(), "kartone");
    }

    @Test
    @DisplayName("a product with a manufacturing time is refused")
    void manufacturingTimeRefuses() {
        Product product = fixture.product("IT-DEL-MT-" + COUNTER.incrementAndGet());
        Long userId = ((Number) entityManager.createNativeQuery("SELECT min(id) FROM users")
                .getSingleResult()).longValue();
        sql("""
                INSERT INTO product_manufacturing_times (user_id, product_id, product_name, date_of_issue, title)
                VALUES (:u, :p, 'IT', current_date, 'IT')""", "u", userId, "p", product.getId());

        assertRefused(product.getId(), "vreme izrade");
    }

    @Test
    @DisplayName("a product with monthly scrap on its operation is refused")
    void monthlyScrapRefuses() {
        PayrollScenarioFixture.Scenario scenario = fixture.scenario().build();
        Product product = fixture.product("IT-DEL-MS-" + COUNTER.incrementAndGet());
        Operation operation = fixture.operation(product, scenario.workCategory(), 40);
        sql("""
                INSERT INTO monthly_scraps (period, operation_id, product_id, quantity)
                VALUES (date_trunc('month', current_date)::date, :o, :p, 2)""",
                "o", operation.getId(), "p", product.getId());

        assertRefused(product.getId(), "škart");
    }

    @Test
    @DisplayName("a mistaken BASIC operation is deleted at once, its automatic-entry rules with it")
    void mistakenStandaloneOperationIsDeleted() {
        PayrollScenarioFixture.Scenario scenario = fixture.scenario().build();
        Long opId = standaloneOperation(scenario);
        // Ticked as automatic by mistake too — a default rule AND an archived assignment.
        sql("""
                INSERT INTO employee_auto_operations (operation_id, coverage) VALUES (:o, 'FULL_SHIFT')""",
                "o", opId);
        sql("""
                INSERT INTO employee_auto_operations (employee_id, operation_id, archived_at)
                VALUES (:e, :o, now())""", "e", scenario.employee().getId(), "o", opId);

        OperationDeletePreview preview = operationDeletionService.preview(opId);
        assertThat(preview.blockers()).isEmpty();
        assertThat(preview.deletable()).isTrue();
        assertThat(preview.autoRules()).isEqualTo(2);

        operationDeletionService.delete(opId);
        entityManager.flush();

        assertThat(count("SELECT count(*) FROM operations WHERE id = :id", opId)).isZero();
        assertThat(count("SELECT count(*) FROM employee_auto_operations WHERE operation_id = :id", opId))
                .isZero();
    }

    @Test
    @DisplayName("a basic operation that was already written onto a karton is refused")
    void workedStandaloneOperationIsRefused() {
        PayrollScenarioFixture.Scenario scenario = fixture.scenario().build();
        Long opId = standaloneOperation(scenario);
        sql("INSERT INTO employee_auto_operations (operation_id, coverage) VALUES (:o, 'FULL_SHIFT')",
                "o", opId);
        Operation operation = entityManager.find(Operation.class, opId);
        WorkShift shift = fixture.workShift(scenario.employee(), LocalDate.now(), 6, 480);
        fixture.workLog(shift, operation, scenario.workCategory(), 60, 120, 0);

        OperationDeletePreview preview = operationDeletionService.preview(opId);
        assertThat(preview.deletable()).isFalse();
        assertThat(preview.blockers())
                .singleElement(InstanceOfAssertFactories.STRING)
                .contains("kartone");
        assertThatThrownBy(() -> operationDeletionService.delete(opId))
                .isInstanceOf(ConflictException.class);
        assertThat(count("SELECT count(*) FROM operations WHERE id = :id", opId)).isEqualTo(1);
        // Refused means its settings are untouched too.
        assertThat(count("SELECT count(*) FROM employee_auto_operations WHERE operation_id = :id", opId))
                .isEqualTo(1);
    }

    @Test
    @DisplayName("an INTERNAL product nobody used is deleted like any other")
    void unusedInternalProductIsDeleted() {
        Product product = fixture.product("IT-DEL-V-" + COUNTER.incrementAndGet());
        sql("UPDATE products SET is_virtual = true WHERE id = :id", product.getId());
        entityManager.flush();
        entityManager.clear();

        assertThat(deletionService.preview(product.getId()).deletable()).isTrue();
        deletionService.delete(product.getId());
        entityManager.flush();

        assertThat(productRepository.findById(product.getId())).isEmpty();
    }

    @Test
    @DisplayName("an INTERNAL product used on a karton is refused like any other")
    void usedInternalProductIsRefused() {
        PayrollScenarioFixture.Scenario scenario = fixture.scenario().build();
        Product product = fixture.product("IT-DEL-VU-" + COUNTER.incrementAndGet());
        Operation operation = fixture.operation(product, scenario.workCategory(), 40);
        sql("UPDATE products SET is_virtual = true WHERE id = :id", product.getId());
        WorkShift shift = fixture.workShift(scenario.employee(), LocalDate.now(), 6, 480);
        fixture.workLog(shift, operation, scenario.workCategory(), 60, 120, 48);

        assertRefused(product.getId(), "kartone");
    }

    private Long standaloneOperation(PayrollScenarioFixture.Scenario scenario) {
        com.aleksandarparipovic.marel_app.operation.dto.OperationCreateRequest request =
                new com.aleksandarparipovic.marel_app.operation.dto.OperationCreateRequest();
        request.setStandalone(true);
        request.setOperationName("IT greškom osnovna " + COUNTER.incrementAndGet());
        request.setWorkCodeCategoryId(scenario.workCategory().getId());
        Long id = operationService.create(request).getOperationId();
        entityManager.flush();
        return id;
    }

    // ── Helpers ──────────────────────────────────────────────────────────────

    private void assertRefused(Long productId, String blockerFragment) {
        entityManager.flush();
        ProductDeletePreview preview = deletionService.preview(productId);
        assertThat(preview.deletable()).isFalse();
        assertThat(preview.blockers())
                .anySatisfy(b -> assertThat(b).containsIgnoringCase(blockerFragment));

        assertThatThrownBy(() -> deletionService.delete(productId))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("ne može obrisati")
                .hasMessageContaining("Arhivirajte");

        // Refused means untouched, not half-deleted.
        assertThat(productRepository.findById(productId)).isPresent();
        assertThat(count("SELECT count(*) FROM products WHERE id = :id", productId)).isEqualTo(1);
    }

    private void insertNormVersion(Long operationId) {
        sql("""
                INSERT INTO operation_norm_versions (operation_id, min_norm, units_per_product, is_current)
                VALUES (:id, 40, 1, true)""", operationId);
    }

    private void sql(String sql, Long id) {
        entityManager.createNativeQuery(sql).setParameter("id", id).executeUpdate();
    }

    private void sql(String sql, Object... params) {
        var query = entityManager.createNativeQuery(sql);
        for (int i = 0; i < params.length; i += 2) {
            query.setParameter((String) params[i], params[i + 1]);
        }
        query.executeUpdate();
    }

    private Long insertReturning(String sql, Object... params) {
        var query = entityManager.createNativeQuery(sql);
        for (int i = 0; i < params.length; i += 2) {
            query.setParameter((String) params[i], params[i + 1]);
        }
        return ((Number) query.getSingleResult()).longValue();
    }

    private long count(String sql, Long id) {
        Number result = (Number) entityManager.createNativeQuery(sql)
                .setParameter("id", id)
                .getSingleResult();
        return result == null ? 0L : result.longValue();
    }
}
