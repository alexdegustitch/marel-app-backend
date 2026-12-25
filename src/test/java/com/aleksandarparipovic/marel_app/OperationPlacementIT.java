package com.aleksandarparipovic.marel_app;

import com.aleksandarparipovic.marel_app.operation.Operation;
import com.aleksandarparipovic.marel_app.operation.OperationGroupService;
import com.aleksandarparipovic.marel_app.operation.OperationService;
import com.aleksandarparipovic.marel_app.operation.dto.OperationCreateRequest;
import com.aleksandarparipovic.marel_app.operation.dto.OperationGroupDtos.OperationGroupCreateRequest;
import com.aleksandarparipovic.marel_app.operation.repository.OperationRepository;
import com.aleksandarparipovic.marel_app.product.Product;
import com.aleksandarparipovic.marel_app.support.AbstractIntegrationTest;
import com.aleksandarparipovic.marel_app.support.PayrollScenarioFixture;
import com.aleksandarparipovic.marel_app.work_code.WorkCodeCategory;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Vlasnik 2026-12-25: a new operation is told "radi se posle / pre" an existing
 * one, and that decides its step. It is order only, never a condition.
 */
@Transactional
class OperationPlacementIT extends AbstractIntegrationTest {

    @Autowired private OperationService operationService;
    @Autowired private OperationGroupService groupService;
    @Autowired private OperationRepository operationRepository;
    @Autowired private PayrollScenarioFixture fixture;
    @Autowired private EntityManager entityManager;

    private Product product;
    private WorkCodeCategory category;
    private Operation first;
    private Operation second;
    private Operation third;

    @BeforeEach
    void setUp() {
        category = fixture.scenario().build().workCategory();
        product = fixture.product("IT-Proizvod-mesto");
        first = fixture.operation(product, category, 40);
        second = fixture.operation(product, category, 40);
        third = fixture.operation(product, category, 40);
    }

    @Test
    @DisplayName("takes the step behind the named one; a whole group makes room together, nobody becomes conditional")
    void afterMovesTheRest() {
        Operation twin = fixture.operation(product, category, 40);
        Long group = group("IT-Mesto");
        groupService.addMember(group, second.getId());
        groupService.addMember(group, twin.getId());
        operationService.changeSortOrder(first.getId(), 1);
        operationService.changeSortOrder(second.getId(), 2);
        operationService.changeSortOrder(third.getId(), 3);

        Long created = create(first.getId(), null);

        assertThat(stepOf(created)).isEqualTo(2);
        assertThat(stepOf(first.getId())).isEqualTo(1);
        assertThat(stepOf(second.getId())).isEqualTo(3);
        assertThat(stepOf(twin.getId())).isEqualTo(3);
        assertThat(stepOf(third.getId())).isEqualTo(4);
        assertThat(operationRepository.findById(created).orElseThrow().isConditional()).isFalse();
    }

    @Test
    @DisplayName("a product without an order starts it, and a named group member brings its group")
    void startsTheOrder() {
        Long group = group("IT-Mesto-2");
        groupService.addMember(group, first.getId());
        groupService.addMember(group, second.getId());

        Long created = create(first.getId(), third.getId());

        assertThat(stepOf(first.getId())).isEqualTo(1);
        assertThat(stepOf(second.getId())).isEqualTo(1);
        assertThat(stepOf(created)).isEqualTo(2);
        assertThat(stepOf(third.getId())).isEqualTo(3);
    }

    @Test
    @DisplayName("two machines of one unplaced group leave no room between them; another product's operation is refused")
    void refuses() {
        Long group = group("IT-Mesto-3");
        groupService.addMember(group, first.getId());
        groupService.addMember(group, second.getId());
        assertThatThrownBy(() -> create(first.getId(), second.getId())).hasMessageContaining("istoj grupi");

        Operation foreign = fixture.operation(fixture.product("IT-Proizvod-mesto-drugi"), category, 40);
        assertThatThrownBy(() -> create(foreign.getId(), null)).hasMessageContaining("ne pripada ovom proizvodu");
    }

    private Long group(String name) {
        OperationGroupCreateRequest request = new OperationGroupCreateRequest();
        request.setProductId(product.getId());
        request.setName(name);
        return groupService.create(request).getId();
    }

    private Long create(Long after, Long before) {
        OperationCreateRequest request = new OperationCreateRequest();
        request.setProductId(product.getId());
        request.setOperationName("IT-Nova-operacija");
        request.setNormRequired(false);
        request.setAfterOperationId(after);
        request.setBeforeOperationId(before);
        Long id = operationService.create(request).getOperationId();
        entityManager.flush();
        entityManager.clear();
        return id;
    }

    private Integer stepOf(Long id) {
        return operationRepository.findById(id).orElseThrow().getSortOrder();
    }
}
