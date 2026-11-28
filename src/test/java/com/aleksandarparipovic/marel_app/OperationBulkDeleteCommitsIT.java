package com.aleksandarparipovic.marel_app;

import com.aleksandarparipovic.marel_app.operation.Operation;
import com.aleksandarparipovic.marel_app.operation.OperationDeletionService;
import com.aleksandarparipovic.marel_app.operation.dto.OperationDeletionDtos.OperationBulkResult;
import com.aleksandarparipovic.marel_app.operation.repository.OperationRepository;
import com.aleksandarparipovic.marel_app.product.Product;
import com.aleksandarparipovic.marel_app.product.repository.ProductRepository;
import com.aleksandarparipovic.marel_app.support.AbstractIntegrationTest;
import com.aleksandarparipovic.marel_app.support.PayrollScenarioFixture;
import com.aleksandarparipovic.marel_app.work_code.WorkCodeCategory;
import com.aleksandarparipovic.marel_app.work_code.repository.WorkCodeCategoryRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The batch delete runs for real — NOT inside the caller's transaction.
 *
 * <p>WHY THIS EXISTS, and why it is the one delete test without
 * {@code @Transactional}. {@code deleteMany} is deliberately not transactional,
 * so each item commits on its own — which only works if {@code delete} is
 * reached through the Spring proxy. Called plainly from inside the same class
 * it would skip the transaction interceptor, the batch would run with no
 * transaction at all, and the first native {@code executeUpdate} would die on
 * {@code TransactionRequiredException} for every single operation. A
 * {@code @Transactional} test hides that completely — it supplies the
 * transaction the code failed to open, and everything passes.
 *
 * <p>Everything this test creates it also removes: a test that COMMITS shares
 * the container with the whole suite, and a leftover karton in a fixture month
 * once broke four unrelated payroll tests. The per-item refusal behaviour
 * (worked operations staying) is covered by the transactional
 * {@code OperationDeleteGuardIT}, so this one needs no karton at all.
 */
class OperationBulkDeleteCommitsIT extends AbstractIntegrationTest {

    private static final AtomicInteger COUNTER = new AtomicInteger();

    @Autowired private OperationDeletionService deletionService;
    @Autowired private OperationRepository operationRepository;
    @Autowired private ProductRepository productRepository;
    @Autowired private WorkCodeCategoryRepository workCodeCategoryRepository;
    @Autowired private PayrollScenarioFixture fixture;

    @Test
    @DisplayName("each operation of a batch commits on its own, outside any caller transaction")
    void batchCommitsPerOperation() {
        int n = COUNTER.incrementAndGet();
        WorkCodeCategory category = workCodeCategoryRepository.saveAndFlush(WorkCodeCategory.builder()
                .categoryNo("IT-DEL-WC-" + n)
                .categoryName("Brisanje serijom " + n)
                .type("WORK")
                .isPaid(true)
                .normMultiplier(1.0)
                .isActive(true)
                .fixedHourlyRate(false)
                .affectsMealAllowance(true)
                .allowsParallelWork(false)
                .displayOrder(10)
                .baseCategory(true)
                .build());
        Product product = fixture.product("IT-DEL-P-" + n);

        Operation first = fixture.operation(product, category, 40);
        Operation second = fixture.operation(product, category, 40);

        try {
            List<OperationBulkResult> results =
                    deletionService.deleteMany(List.of(first.getId(), second.getId()));

            // Without a per-item transaction BOTH would have failed on
            // TransactionRequiredException and both rows would still be here.
            assertThat(results).hasSize(2);
            assertThat(results).allMatch(OperationBulkResult::ok);
            assertThat(operationRepository.findById(first.getId())).isEmpty();
            assertThat(operationRepository.findById(second.getId())).isEmpty();
        } finally {
            // Committed data outlives this test; put the container back the way
            // it was found. The operations are already gone on the happy path.
            operationRepository.deleteAll(operationRepository.findAllById(
                    List.of(first.getId(), second.getId())));
            productRepository.deleteById(product.getId());
            workCodeCategoryRepository.deleteById(category.getId());
        }
    }
}
