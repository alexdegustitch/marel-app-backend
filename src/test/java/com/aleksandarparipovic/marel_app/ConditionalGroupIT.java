package com.aleksandarparipovic.marel_app;

import com.aleksandarparipovic.marel_app.common.ConflictException;
import com.aleksandarparipovic.marel_app.operation.Operation;
import com.aleksandarparipovic.marel_app.operation.OperationGroupService;
import com.aleksandarparipovic.marel_app.operation.OperationService;
import com.aleksandarparipovic.marel_app.operation.dto.OperationDependencyRefDto;
import com.aleksandarparipovic.marel_app.operation.dto.OperationGroupDtos.OperationGroupCreateRequest;
import com.aleksandarparipovic.marel_app.operation.repository.OperationRepository;
import com.aleksandarparipovic.marel_app.product.Product;
import com.aleksandarparipovic.marel_app.product_manufacturing_time.ProductManufacturingTimeService;
import com.aleksandarparipovic.marel_app.product_manufacturing_time.dto.ProductManufacturingTimeCreateRequest;
import com.aleksandarparipovic.marel_app.product_manufacturing_time.dto.ProductManufacturingTimeOperationRequest;
import com.aleksandarparipovic.marel_app.role.Role;
import com.aleksandarparipovic.marel_app.role.RoleRepository;
import com.aleksandarparipovic.marel_app.support.AbstractIntegrationTest;
import com.aleksandarparipovic.marel_app.support.PayrollScenarioFixture;
import com.aleksandarparipovic.marel_app.user.User;
import com.aleksandarparipovic.marel_app.user.UserAccountStatus;
import com.aleksandarparipovic.marel_app.user.UserRepository;
import com.aleksandarparipovic.marel_app.work_code.WorkCodeCategory;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

/**
 * Vlasnik 2026-12-10: a group of interchangeable machines may be CONDITIONAL —
 * "Sečenje lima" or "Sečenje lima PANCO", both only with Štancovanje — as long
 * as every member carries the same triggers. And the default may leave its
 * group: the radio passes to the next live member.
 */
@Transactional
class ConditionalGroupIT extends AbstractIntegrationTest {

    @Autowired private OperationGroupService groupService;
    @Autowired private OperationService operationService;
    @Autowired private OperationRepository operationRepository;
    @Autowired private ProductManufacturingTimeService timeService;
    @Autowired private UserRepository userRepository;
    @Autowired private RoleRepository roleRepository;
    @Autowired private PayrollScenarioFixture fixture;
    @Autowired private EntityManager entityManager;

    private Product product;
    private WorkCodeCategory category;
    private Operation stancovanje;
    private Operation savijanje;

    @BeforeEach
    void setUp() {
        category = fixture.scenario().build().workCategory();
        product = fixture.product("IT-Proizvod-uslovna-grupa");
        stancovanje = fixture.operation(product, category, 40);
        savijanje = fixture.operation(product, category, 40);
    }

    @Test
    @DisplayName("a condition set on one member applies to the whole group")
    void conditionCoversTheGroup() {
        Operation secenje = fixture.operation(product, category, 50);
        Operation panco = fixture.operation(product, category, 50);
        Long group = group("IT-Sečenje", secenje, panco);

        operationService.setDependencies(secenje.getId(), List.of(stancovanje.getId()));
        flushAndClear();

        assertThat(triggersOf(secenje)).containsExactly(stancovanje.getId());
        assertThat(triggersOf(panco)).containsExactly(stancovanje.getId());
        assertThat(reload(panco).isConditional()).isTrue();

        // Re-sending the same list is idempotent (uq_od_pair, delta not clear+add).
        operationService.setDependencies(panco.getId(), List.of(stancovanje.getId()));
        flushAndClear();
        assertThat(triggersOf(secenje)).containsExactly(stancovanje.getId());

        // A member cannot be the group's own trigger.
        assertThatThrownBy(() -> operationService.setDependencies(secenje.getId(), List.of(panco.getId())))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("istoj grupi");

        // An empty list makes the whole group ordinary again.
        operationService.setDependencies(panco.getId(), List.of());
        flushAndClear();
        assertThat(reload(secenje).isConditional()).isFalse();
        assertThat(reload(panco).isConditional()).isFalse();
        assertThat(operationRepository.findByOperationGroup_Id(group)).hasSize(2);
    }

    @Test
    @DisplayName("a plain operation joining a conditional group inherits it; a different condition is refused")
    void joiningFollowsTheGroupsCondition() {
        Operation secenje = fixture.operation(product, category, 50);
        operationService.setDependencies(secenje.getId(), List.of(stancovanje.getId()));
        Long group = group("IT-Sečenje-2", secenje);

        Operation laser = fixture.operation(product, category, 50);
        groupService.addMember(group, laser.getId());
        flushAndClear();
        assertThat(reload(laser).isConditional()).isTrue();
        assertThat(triggersOf(laser)).containsExactly(stancovanje.getId());

        Operation rucno = fixture.operation(product, category, 50);
        operationService.setDependencies(rucno.getId(), List.of(savijanje.getId()));
        assertThatThrownBy(() -> groupService.addMember(group, rucno.getId()))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("iste uslove");

        // A trigger of another conditional may not become conditional by joining (no chains).
        Operation okidacDrugima = fixture.operation(product, category, 50);
        Operation zavisna = fixture.operation(product, category, 50);
        operationService.setDependencies(zavisna.getId(), List.of(okidacDrugima.getId()));
        assertThatThrownBy(() -> groupService.addMember(group, okidacDrugima.getId()))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("lanci");
    }

    @Test
    @DisplayName("the default may leave its group; the next member takes the radio, wrapping to the first")
    void defaultHandsOverOnLeaving() {
        Operation a = fixture.operation(product, category, 40);
        Operation b = fixture.operation(product, category, 40);
        Operation c = fixture.operation(product, category, 40);
        Long group = group("IT-Presa", a, b, c);
        groupService.setDefault(group, b.getId());

        groupService.removeMember(group, b.getId());
        flushAndClear();
        assertThat(defaultOf(group)).isEqualTo(c.getId());
        assertThat(reload(b).isGroupDefault()).isFalse();

        // c was the last by order — the radio wraps to a.
        groupService.removeMember(group, c.getId());
        flushAndClear();
        assertThat(defaultOf(group)).isEqualTo(a.getId());

        // The last member leaves — nothing left to hold the radio.
        groupService.removeMember(group, a.getId());
        flushAndClear();
        assertThat(operationRepository.findByOperationGroup_Id(group)).isEmpty();
    }

    @Test
    @DisplayName("vreme izrade: with the trigger in, ONE machine of a conditional group is enough")
    void manufacturingTimeNeedsOneMachineOfTheGroup() {
        Operation secenje = fixture.operation(product, category, 50);
        Operation panco = fixture.operation(product, category, 50);
        group("IT-Sečenje-3", secenje, panco);
        operationService.setDependencies(secenje.getId(), List.of(stancovanje.getId()));
        flushAndClear();

        // Štancovanje in, cutting on PANCO only — valid.
        timeService.createForUser(time(line(stancovanje, false), line(secenje, true), line(panco, false)), user());

        // Štancovanje in, no machine of the cutting group — refused.
        assertThatThrownBy(() -> timeService.createForUser(
                time(line(stancovanje, false), line(secenje, true), line(panco, true)), user()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("jednu mašinu grupe");
    }

    // ── V100: the trigger is a whole group ───────────────────────────────────

    @Test
    @DisplayName("a condition on a group follows its membership, and both sides show it")
    void conditionOnAWholeGroup() {
        Operation hico = fixture.operation(product, category, 40);
        Operation schuler = fixture.operation(product, category, 40);
        Long presa = group("IT-Presa-okidač", hico, schuler);
        Operation kontrola = fixture.operation(product, category, 50);

        // A member named beside its own group is redundant — the group covers it.
        operationService.setDependencies(
                kontrola.getId(), List.of(hico.getId(), stancovanje.getId()), List.of(presa));
        flushAndClear();

        var deps = operationService.getDependencies(kontrola.getId());
        assertThat(deps.conditional()).isTrue();
        assertThat(deps.dependsOn())
                .extracting(OperationDependencyRefDto::operationId, OperationDependencyRefDto::groupId)
                .containsExactlyInAnyOrder(
                        tuple(hico.getId(), presa), tuple(schuler.getId(), presa),
                        tuple(stancovanje.getId(), null));
        assertThat(operationService.getDependencies(schuler.getId()).requiredBy())
                .singleElement()
                .satisfies(ref -> {
                    assertThat(ref.operationId()).isEqualTo(kontrola.getId());
                    assertThat(ref.groupId()).isEqualTo(presa);
                });

        // Re-sending is idempotent (uq_od_group_pair, delta not clear+add).
        operationService.setDependencies(kontrola.getId(), List.of(stancovanje.getId()), List.of(presa));
        flushAndClear();

        // Štancovanje joins the group: the group covers it, its own row goes.
        groupService.addMember(presa, stancovanje.getId());
        flushAndClear();
        assertThat(operationService.getDependencies(kontrola.getId()).dependsOn())
                .extracting(OperationDependencyRefDto::operationId, OperationDependencyRefDto::groupId)
                .containsExactlyInAnyOrder(
                        tuple(hico.getId(), presa), tuple(schuler.getId(), presa),
                        tuple(stancovanje.getId(), presa));

        // … and one that leaves is no longer a trigger.
        groupService.removeMember(presa, hico.getId());
        flushAndClear();
        assertThat(operationService.getDependencies(kontrola.getId()).dependsOn())
                .extracting(OperationDependencyRefDto::operationId)
                .containsExactlyInAnyOrder(schuler.getId(), stancovanje.getId());
    }

    @Test
    @DisplayName("pravilo A: a group somebody waits on is neither archived nor deleted, and keeps its last machine")
    void triggerGroupStays() {
        Long presa = group("IT-Presa-A", stancovanje, savijanje);
        Operation kontrola = fixture.operation(product, category, 50);
        operationService.setDependencies(kontrola.getId(), List.of(), List.of(presa));
        flushAndClear();

        assertThatThrownBy(() -> groupService.archive(presa))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining(kontrola.getOpName())
                .hasMessageContaining("Prvo skinite uslov");
        assertThatThrownBy(() -> groupService.delete(presa))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining(kontrola.getOpName());
        groupService.removeMember(presa, savijanje.getId());
        assertThatThrownBy(() -> groupService.removeMember(presa, stancovanje.getId()))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("poslednja mašina");
        flushAndClear();
        assertThat(operationRepository.findByOperationGroup_Id(presa)).hasSize(1);

        // With the condition gone the group is free again.
        operationService.setDependencies(kontrola.getId(), List.of(), List.of());
        flushAndClear();
        groupService.delete(presa);
        flushAndClear();
        assertThat(reload(kontrola).isConditional()).isFalse();
    }

    @Test
    @DisplayName("no chains and no self-reference through groups")
    void groupTriggersDoNotChain() {
        Operation a = fixture.operation(product, category, 40);
        Operation b = fixture.operation(product, category, 40);
        Operation c = fixture.operation(product, category, 50);
        Long trigger = group("IT-Okidač", a, b);
        Long conditional = group("IT-Uslovna", c);
        Long other = fixture.product("IT-Drugi-proizvod").getId();

        assertThatThrownBy(() -> operationService.setDependencies(a.getId(), List.of(), List.of(trigger)))
                .hasMessageContaining("sama od sebe");

        operationService.setDependencies(c.getId(), List.of(), List.of(trigger));
        flushAndClear();

        // Member of the trigger group becoming conditional → chain.
        assertThatThrownBy(() -> operationService.setDependencies(a.getId(), List.of(stancovanje.getId())))
                .hasMessageContaining("lanci");
        // The conditional group as somebody's trigger → chain.
        assertThatThrownBy(() -> operationService.setDependencies(
                stancovanje.getId(), List.of(), List.of(conditional)))
                .hasMessageContaining("lanci");
        // A conditional operation joining the trigger group → chain.
        Operation uslovna = fixture.operation(product, category, 40);
        operationService.setDependencies(uslovna.getId(), List.of(savijanje.getId()));
        assertThatThrownBy(() -> groupService.addMember(trigger, uslovna.getId()))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("lanci");

        // A plain machine joining the conditional group inherits the GROUP trigger.
        Operation laser = fixture.operation(product, category, 50);
        groupService.addMember(conditional, laser.getId());
        flushAndClear();
        assertThat(operationService.getDependencies(laser.getId()).dependsOn())
                .extracting(OperationDependencyRefDto::groupId).containsOnly(trigger);

        // A group of another product is refused.
        OperationGroupCreateRequest create = new OperationGroupCreateRequest();
        create.setProductId(other);
        create.setName("IT-Tuđa");
        Long foreign = groupService.create(create).getId();
        assertThatThrownBy(() -> operationService.setDependencies(c.getId(), List.of(), List.of(foreign)))
                .hasMessageContaining("istom proizvodu");
    }

    @Test
    @DisplayName("vreme izrade: any machine of the trigger group brings the conditional in")
    void manufacturingTimeWithAGroupTrigger() {
        Operation hico = fixture.operation(product, category, 40);
        Operation schuler = fixture.operation(product, category, 40);
        Long presa = group("IT-Presa-vreme", hico, schuler);
        Operation kontrola = fixture.operation(product, category, 50);
        operationService.setDependencies(kontrola.getId(), List.of(), List.of(presa));
        flushAndClear();

        timeService.createForUser(time(line(hico, true), line(schuler, false), line(kontrola, false)), user());

        assertThatThrownBy(() -> timeService.createForUser(
                time(line(hico, true), line(schuler, false), line(kontrola, true)), user()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("ide uz grupu");
        assertThatThrownBy(() -> timeService.createForUser(
                time(line(hico, true), line(schuler, true), line(kontrola, false)), user()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("samo uz: grupu");
    }

    // ── helpers ──────────────────────────────────────────────────────────────

    private Long group(String name, Operation... members) {
        OperationGroupCreateRequest create = new OperationGroupCreateRequest();
        create.setProductId(product.getId());
        create.setName(name + "-" + System.nanoTime());
        Long id = groupService.create(create).getId();
        for (Operation member : members) {
            groupService.addMember(id, member.getId());
        }
        return id;
    }

    private List<Long> triggersOf(Operation operation) {
        return reload(operation).getDependsOn().stream().map(d -> d.getOperation().getId()).toList();
    }

    private Operation reload(Operation operation) {
        return operationRepository.findById(operation.getId()).orElseThrow();
    }

    private Long defaultOf(Long groupId) {
        var defaults = operationRepository.findByOperationGroup_Id(groupId).stream()
                .filter(Operation::isGroupDefault)
                .toList();
        assertThat(defaults).hasSize(1);
        return defaults.getFirst().getId();
    }

    private void flushAndClear() {
        entityManager.flush();
        entityManager.clear();
    }

    private ProductManufacturingTimeOperationRequest line(Operation operation, boolean excluded) {
        ProductManufacturingTimeOperationRequest line = new ProductManufacturingTimeOperationRequest();
        line.setOperationId(operation.getId());
        line.setOperationName(operation.getOpName());
        line.setUnitsPerProductSnapshot(1);
        line.setNormSnapshot(BigDecimal.valueOf(50));
        line.setExcluded(excluded);
        return line;
    }

    private ProductManufacturingTimeCreateRequest time(ProductManufacturingTimeOperationRequest... lines) {
        ProductManufacturingTimeCreateRequest req = new ProductManufacturingTimeCreateRequest();
        req.setProductId(product.getId());
        req.setTitle("Uslovna grupa " + System.nanoTime());
        req.setProductName(product.getProductName());
        req.setManufacturingCoefficient(BigDecimal.ONE);
        req.setProductsPerHour(BigDecimal.TEN);
        req.setManufacturingTimeSeconds(360);
        req.setOperations(new java.util.ArrayList<>(List.of(lines)));
        return req;
    }

    private User user() {
        Role role = roleRepository.findAll().stream().findFirst().orElseThrow();
        long n = System.nanoTime();
        return userRepository.save(User.builder()
                .username("cg-" + n).passwordHash("x").firstName("Test").lastName("Cg")
                .emailAddress("cg-" + n + "@example.rs").role(role)
                .accountStatus(UserAccountStatus.ACTIVE).active(true).build());
    }
}
