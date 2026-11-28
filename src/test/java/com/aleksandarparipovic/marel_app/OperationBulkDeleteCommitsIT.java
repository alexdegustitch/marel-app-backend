package com.aleksandarparipovic.marel_app;

import com.aleksandarparipovic.marel_app.operation.Operation;
import com.aleksandarparipovic.marel_app.operation.OperationDeletionService;
import com.aleksandarparipovic.marel_app.operation.dto.OperationDeletionDtos.OperationBulkResult;
import com.aleksandarparipovic.marel_app.operation.repository.OperationRepository;
import com.aleksandarparipovic.marel_app.support.AbstractIntegrationTest;
import com.aleksandarparipovic.marel_app.support.PayrollScenarioFixture;
import com.aleksandarparipovic.marel_app.work_shift.WorkShift;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The batch delete runs for real — NOT inside the caller's transaction.
 *
 * <p>WHY THIS EXISTS, and why it is the one delete test without
 * {@code @Transactional}. {@code deleteMany} is deliberately not transactional:
 * of twenty ticked operations, the two a karton already names must not take the
 * other eighteen down with them, so each one commits on its own. That only
 * works if {@code delete} is reached through the Spring proxy. Called plainly
 * from inside the same class it would skip the transaction interceptor, the
 * batch would run with no transaction at all, and the first native
 * {@code executeUpdate} would throw {@code TransactionRequiredException} for
 * every single operation.
 *
 * <p>A {@code @Transactional} test hides that completely — it supplies the
 * transaction the code failed to open, and everything passes. So this test
 * commits, and cleans up after itself in the one case where the subject
 * survives.
 */
class OperationBulkDeleteCommitsIT extends AbstractIntegrationTest {

    @Autowired private OperationDeletionService deletionService;
    @Autowired private OperationRepository operationRepository;
    @Autowired private PayrollScenarioFixture fixture;

    @Test
    @DisplayName("each operation of a batch commits on its own, outside any caller transaction")
    void batchCommitsPerOperation() {
        PayrollScenarioFixture.Scenario scenario = fixture.scenario().build();
        WorkShift shift = fixture.workShift(scenario.employee(), LocalDate.now(), 6, 480);

        Operation free = fixture.operation(scenario.workCategory(), 40);
        Operation worked = fixture.operation(scenario.workCategory(), 40);
        fixture.workLog(shift, worked, scenario.workCategory(), 60, 120, 48);

        List<OperationBulkResult> results =
                deletionService.deleteMany(List.of(free.getId(), worked.getId()));

        assertThat(results).hasSize(2);
        // The unused one is gone for good, not merely gone from a transaction
        // that was about to roll back.
        assertThat(operationRepository.findById(free.getId())).isEmpty();
        // The worked one refused, and refusing it did not poison the batch.
        assertThat(operationRepository.findById(worked.getId())).isPresent();
        assertThat(results.stream().filter(OperationBulkResult::ok)).hasSize(1);
    }
}
