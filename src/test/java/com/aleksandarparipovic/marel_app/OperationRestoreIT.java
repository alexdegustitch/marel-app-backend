package com.aleksandarparipovic.marel_app;

import com.aleksandarparipovic.marel_app.archive_event.ArchiveEntityType;
import com.aleksandarparipovic.marel_app.archive_event.ArchiveEvent;
import com.aleksandarparipovic.marel_app.archive_event.ArchiveEventService;
import com.aleksandarparipovic.marel_app.common.ConflictException;
import com.aleksandarparipovic.marel_app.operation.Operation;
import com.aleksandarparipovic.marel_app.operation.OperationService;
import com.aleksandarparipovic.marel_app.operation.repository.OperationRepository;
import com.aleksandarparipovic.marel_app.product.Product;
import com.aleksandarparipovic.marel_app.product.repository.ProductRepository;
import com.aleksandarparipovic.marel_app.role.RoleRepository;
import com.aleksandarparipovic.marel_app.support.AbstractIntegrationTest;
import com.aleksandarparipovic.marel_app.support.PayrollScenarioFixture;
import com.aleksandarparipovic.marel_app.user.User;
import com.aleksandarparipovic.marel_app.user.UserRepository;
import com.aleksandarparipovic.marel_app.user.UserService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * A manually archived operation can return (V80) — and the one rule left is
 * enforced where it belongs.
 *
 * <p>WHY THIS EXISTS. The database itself used to raise on this exact UPDATE
 * ("kreirajte novu verziju operacije"), so the restore below passing AT ALL is
 * the proof that V80 landed — a service test and a migration test in one. The
 * guard that replaces the blanket ban is the second test: an operation does
 * not come back onto an archived product, because the product's own restore is
 * the way back for the whole family.
 */
@Transactional
class OperationRestoreIT extends AbstractIntegrationTest {

    private static final AtomicInteger COUNTER = new AtomicInteger();

    @Autowired private OperationService operationService;
    @Autowired private OperationRepository operationRepository;
    @Autowired private ProductRepository productRepository;
    @Autowired private ArchiveEventService archiveEventService;
    @Autowired private PayrollScenarioFixture fixture;
    @Autowired private UserService userService;
    @Autowired private UserRepository userRepository;
    @Autowired private RoleRepository roleRepository;

    @Test
    @DisplayName("a manually archived operation returns clean, and both decisions are on record")
    void manualArchiveComesBack() {
        PayrollScenarioFixture.Scenario scenario = fixture.scenario().build();
        Operation operation = fixture.operation(scenario.workCategory(), 40);
        Long id = operation.getId();

        operationService.archiveVerified(id, "pogrešna tehnologija", anActor());
        operationRepository.flush();

        operationService.restoreOperation(id);
        operationRepository.flush();

        Operation restored = operationRepository.findById(id).orElseThrow();
        assertThat(restored.isArchived()).isFalse();
        assertThat(restored.isActive()).isTrue();
        // The columns carry only the CURRENT archive — gone with the return…
        assertThat(restored.getArchivedReason()).isNull();
        assertThat(restored.getArchivedBy()).isNull();

        // …because the history lives in the events, which survive it.
        List<ArchiveEvent> history = archiveEventService.history(ArchiveEntityType.OPERATION, id);
        assertThat(history).hasSize(2);
        assertThat(history.get(0).getAction()).isEqualTo(ArchiveEvent.Action.RESTORE);
        assertThat(history.get(1).getAction()).isEqualTo(ArchiveEvent.Action.ARCHIVE);
        assertThat(history.get(1).getReason()).isEqualTo("pogrešna tehnologija");
    }

    @Test
    @DisplayName("an operation does not return onto an archived product")
    void refusedWhileProductIsArchived() {
        PayrollScenarioFixture.Scenario scenario = fixture.scenario().build();
        Product product = fixture.product("IT-RESTORE-P");
        Operation operation = fixture.operation(product, scenario.workCategory(), 40);

        operation.archive();
        operationRepository.saveAndFlush(operation);
        product.archive();
        productRepository.saveAndFlush(product);

        assertThatThrownBy(() -> operationService.restoreOperation(operation.getId()))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("prvo vratite proizvod");

        assertThat(operationRepository.findById(operation.getId()).orElseThrow().isArchived())
                .isTrue();
    }

    private User anActor() {
        int n = COUNTER.incrementAndGet();
        String role = roleRepository.findAll().getFirst().getRoleName();
        return userRepository.findById(userService.create(
                "oprestore" + n, "Lozinka123!", "oprestore" + n + "@marel.rs",
                "Petar", "Petrović" + n, null, role).getId()).orElseThrow();
    }
}
