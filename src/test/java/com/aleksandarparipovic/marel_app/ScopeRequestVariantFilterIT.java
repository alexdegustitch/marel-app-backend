package com.aleksandarparipovic.marel_app;

import com.aleksandarparipovic.marel_app.operation.Operation;
import com.aleksandarparipovic.marel_app.operation.OperationGroupService;
import com.aleksandarparipovic.marel_app.operation.OperationService;
import com.aleksandarparipovic.marel_app.operation.dto.OperationGroupDtos.OperationGroupCreateRequest;
import com.aleksandarparipovic.marel_app.operation.repository.OperationRepository;
import com.aleksandarparipovic.marel_app.product.Product;
import com.aleksandarparipovic.marel_app.product.repository.ProductRepository;
import com.aleksandarparipovic.marel_app.product_family.ProductFamily;
import com.aleksandarparipovic.marel_app.product_family.ProductFamilyRepository;
import com.aleksandarparipovic.marel_app.product_type.ProductType;
import com.aleksandarparipovic.marel_app.product_type.ProductTypeRepository;
import com.aleksandarparipovic.marel_app.product_variant.ProductVariantRepository;
import com.aleksandarparipovic.marel_app.product_variant.ProductVariantService;
import com.aleksandarparipovic.marel_app.product_variant.dto.ProductVariantDtos.ProductVariantCreateRequest;
import com.aleksandarparipovic.marel_app.production_order.ProductionOrder;
import com.aleksandarparipovic.marel_app.production_order.ProductionOrderStatus;
import com.aleksandarparipovic.marel_app.production_order.repository.ProductionOrderRepository;
import com.aleksandarparipovic.marel_app.production_order_line_item.ProductionOrderLineItem;
import com.aleksandarparipovic.marel_app.production_order_line_item.repository.ProductionOrderLineItemRepository;
import com.aleksandarparipovic.marel_app.production_order_scope_request.ProductionOrderScopeRequestScope;
import com.aleksandarparipovic.marel_app.production_order_scope_request.ProductionOrderScopeRequestService;
import com.aleksandarparipovic.marel_app.production_order_scope_request.dto.*;
import com.aleksandarparipovic.marel_app.role.Role;
import com.aleksandarparipovic.marel_app.role.RoleRepository;
import com.aleksandarparipovic.marel_app.support.AbstractIntegrationTest;
import com.aleksandarparipovic.marel_app.user.User;
import com.aleksandarparipovic.marel_app.user.UserAccountStatus;
import com.aleksandarparipovic.marel_app.user.UserRepository;
import com.aleksandarparipovic.marel_app.variant_attribute.VariantAttribute;
import com.aleksandarparipovic.marel_app.variant_attribute.VariantAttributeOption;
import com.aleksandarparipovic.marel_app.variant_attribute.VariantAttributeOptionRepository;
import com.aleksandarparipovic.marel_app.variant_attribute.VariantAttributeRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The razrada of a line lists only the operations that apply to the line's
 * variant: unbound ones always, a bound one only when EVERY value it is bound
 * to is among the variant's values. Saving an operation of another variant is
 * refused. A group of interchangeable machines is ONE row, and a conditional
 * operation is needed only together with one of its triggers. Not
 * {@code @Transactional}, like {@code ProductionOrderScopeRequestIT}.
 */
class ScopeRequestVariantFilterIT extends AbstractIntegrationTest {

    private static final AtomicInteger COUNTER = new AtomicInteger();

    @Autowired private ProductionOrderScopeRequestService service;
    @Autowired private OperationService operationService;
    @Autowired private OperationGroupService groupService;
    @Autowired private OperationRepository operationRepository;
    @Autowired private ProductVariantService variantService;
    @Autowired private ProductVariantRepository variantRepository;
    @Autowired private ProductRepository productRepository;
    @Autowired private ProductTypeRepository typeRepository;
    @Autowired private ProductFamilyRepository familyRepository;
    @Autowired private VariantAttributeRepository attributeRepository;
    @Autowired private VariantAttributeOptionRepository optionRepository;
    @Autowired private ProductionOrderRepository orderRepository;
    @Autowired private ProductionOrderLineItemRepository lineItemRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private RoleRepository roleRepository;

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    private User newUser(String prefix) {
        int n = COUNTER.incrementAndGet();
        Role role = roleRepository.findAll().stream().findFirst().orElseThrow();
        return userRepository.save(User.builder()
                .username(prefix + "-sv-" + n + "-" + System.nanoTime())
                .passwordHash("x")
                .firstName("Test")
                .lastName(prefix + n)
                .emailAddress(prefix + "-sv-" + n + "-" + System.nanoTime() + "@example.rs")
                .role(role)
                .accountStatus(UserAccountStatus.ACTIVE)
                .active(true)
                .build());
    }

    private Operation operation(Product product, String name) {
        Operation operation = new Operation();
        operation.setProduct(product);
        operation.setOpName(name + " " + COUNTER.incrementAndGet());
        operation.setUnitsPerProduct(1);
        operation.setNormRequired(false);
        return operationRepository.saveAndFlush(operation);
    }

    @Test
    @DisplayName("the razrada lists only the operations of the line's variant, and refuses another variant's")
    void razradaFollowsTheLinesVariant() {
        ProductFamily family = familyRepository.saveAndFlush(
                ProductFamily.builder().name("IT-Fam-scopevar-" + System.nanoTime()).build());
        ProductType type = typeRepository.saveAndFlush(ProductType.builder()
                .family(family)
                .name("IT-Tip-scopevar-" + System.nanoTime())
                .code("ITSV" + COUNTER.incrementAndGet())
                .build());
        VariantAttribute x = attributeRepository.saveAndFlush(VariantAttribute.builder()
                .productType(type).name("X").required(true).build());
        VariantAttribute y = attributeRepository.saveAndFlush(VariantAttribute.builder()
                .productType(type).name("Y").required(true).build());
        VariantAttributeOption x1 = optionRepository.saveAndFlush(
                VariantAttributeOption.builder().attribute(x).value("X1").build());
        VariantAttributeOption x2 = optionRepository.saveAndFlush(
                VariantAttributeOption.builder().attribute(x).value("X2").build());
        VariantAttributeOption y1 = optionRepository.saveAndFlush(
                VariantAttributeOption.builder().attribute(y).value("Y1").build());
        VariantAttributeOption y2 = optionRepository.saveAndFlush(
                VariantAttributeOption.builder().attribute(y).value("Y2").build());

        Product product = new Product();
        product.setProductName("IT-Proizvod-scopevar-" + System.nanoTime());
        product.setActive(true);
        product.setProductType(type);
        product = productRepository.saveAndFlush(product);

        Operation unbound = operation(product, "Svima");
        Operation onX1 = operation(product, "Uz X1");
        Operation onX2 = operation(product, "Uz X2");
        Operation onX1Y2 = operation(product, "Uz X1+Y2");
        Operation onX1Y1 = operation(product, "Uz X1+Y1");
        operationService.setBinding(onX1.getId(), List.of(x1.getId()));
        operationService.setBinding(onX2.getId(), List.of(x2.getId()));
        operationService.setBinding(onX1Y2.getId(), List.of(x1.getId(), y2.getId()));
        operationService.setBinding(onX1Y1.getId(), List.of(x1.getId(), y1.getId()));

        ProductVariantCreateRequest variantRequest = new ProductVariantCreateRequest();
        variantRequest.setOptionIds(List.of(x1.getId(), y2.getId()));
        Long variantId = variantService.create(product.getId(), variantRequest).getId();

        int n = COUNTER.incrementAndGet();
        ProductionOrder order = orderRepository.save(ProductionOrder.builder()
                .code("SV-" + n + "-" + System.nanoTime())
                .name("Nalog " + n)
                .status(ProductionOrderStatus.CREATED)
                .testingRequired(false)
                .isHighPriority(false)
                .isAnnounced(false)
                .hasSuccessiveDeliveries(false)
                .isActive(true)
                .build());
        ProductionOrderLineItem line = new ProductionOrderLineItem();
        line.setProductionOrder(order);
        line.setProduct(product);
        line.setQuantity(10);
        line.setLineOrder(1);
        line.setIsActive(true);
        line.setProductVariant(variantRepository.findById(variantId).orElseThrow());
        lineItemRepository.saveAndFlush(line);

        User requester = newUser("requester");
        User processor = newUser("processor");
        ProductionOrderScopeRequestCreateRequest create = new ProductionOrderScopeRequestCreateRequest();
        create.setProductionOrderId(order.getId());
        create.setScope(ProductionOrderScopeRequestScope.ORDER);
        Long requestId = service.create(create, requester.getId()).id();

        var detail = service.getDetail(requestId, requester.getId());
        assertThat(detail.items().get(0).operations())
                .extracting(ProductionOrderScopeOperationResponse::operationId)
                .containsExactlyInAnyOrder(unbound.getId(), onX1.getId(), onX1Y2.getId());
        assertThat(detail.items().get(0).line().variantLabel()).contains("X1").contains("Y2");

        // An operation of another variant is refused on save.
        service.assign(requestId, processor.getId(), null);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        "supervisor", "n/a", List.of(new SimpleGrantedAuthority("ROLE_supervisor"))));

        ProductionOrderScopeResultRequest payload = new ProductionOrderScopeResultRequest();
        ProductionOrderScopeResultRequest.Item answer = new ProductionOrderScopeResultRequest.Item();
        answer.setItemId(detail.items().get(0).line().itemId());
        ProductionOrderScopeResultRequest.Operation foreign = new ProductionOrderScopeResultRequest.Operation();
        foreign.setOperationId(onX2.getId());
        foreign.setNeeded(true);
        foreign.setUnitsPerProduct(1);
        answer.setOperations(List.of(foreign));
        payload.setItems(List.of(answer));

        assertThatThrownBy(() -> service.saveDraft(requestId, processor.getId(), payload))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("ne važi za varijantu");
    }

    private ProductionOrder orderWith(Product product) {
        int n = COUNTER.incrementAndGet();
        ProductionOrder order = orderRepository.save(ProductionOrder.builder()
                .code("SG-" + n + "-" + System.nanoTime())
                .name("Nalog " + n)
                .status(ProductionOrderStatus.CREATED)
                .testingRequired(false)
                .isHighPriority(false)
                .isAnnounced(false)
                .hasSuccessiveDeliveries(false)
                .isActive(true)
                .build());
        ProductionOrderLineItem line = new ProductionOrderLineItem();
        line.setProductionOrder(order);
        line.setProduct(product);
        line.setQuantity(10);
        line.setLineOrder(1);
        line.setIsActive(true);
        lineItemRepository.saveAndFlush(line);
        return order;
    }

    private static ProductionOrderScopeResultRequest.Operation decided(Long operationId, boolean needed) {
        ProductionOrderScopeResultRequest.Operation decided = new ProductionOrderScopeResultRequest.Operation();
        decided.setOperationId(operationId);
        decided.setNeeded(needed);
        decided.setUnitsPerProduct(needed ? 1 : null);
        return decided;
    }

    private static ProductionOrderScopeResultRequest answer(
            Long itemId, ProductionOrderScopeResultRequest.Operation... operations) {
        ProductionOrderScopeResultRequest.Item item = new ProductionOrderScopeResultRequest.Item();
        item.setItemId(itemId);
        item.setOperations(List.of(operations));
        ProductionOrderScopeResultRequest payload = new ProductionOrderScopeResultRequest();
        payload.setItems(List.of(item));
        return payload;
    }

    @Test
    @DisplayName("a group is one row, and a conditional operation goes only with its trigger")
    void groupIsOneRowAndConditionalFollowsItsTrigger() {
        Product product = new Product();
        product.setProductName("IT-Proizvod-scopegrp-" + System.nanoTime());
        product.setActive(true);
        product = productRepository.saveAndFlush(product);

        Operation pakovanje = operation(product, "Pakovanje");
        Operation obicna = operation(product, "Štancovanje obično");
        Operation hico = operation(product, "Štancovanje HICO");
        Operation secenje = operation(product, "Sečenje lima");

        OperationGroupCreateRequest create = new OperationGroupCreateRequest();
        create.setProductId(product.getId());
        create.setName("Štancovanje " + COUNTER.incrementAndGet());
        Long groupId = groupService.create(create).getId();
        groupService.addMember(groupId, obicna.getId());
        groupService.addMember(groupId, hico.getId());
        groupService.setDefault(groupId, obicna.getId());
        operationService.setDependencies(secenje.getId(), List.of(obicna.getId()));

        User requester = newUser("requester");
        User processor = newUser("processor");
        ProductionOrderScopeRequestCreateRequest request = new ProductionOrderScopeRequestCreateRequest();
        request.setProductionOrderId(orderWith(product).getId());
        request.setScope(ProductionOrderScopeRequestScope.ORDER);
        Long requestId = service.create(request, requester.getId()).id();

        var operations = service.getDetail(requestId, requester.getId()).items().get(0).operations();
        // The group is ONE row, carried by its default member, naming both machines.
        assertThat(operations).extracting(ProductionOrderScopeOperationResponse::operationId)
                .containsExactlyInAnyOrder(pakovanje.getId(), obicna.getId(), secenje.getId());
        var groupRow = operations.stream()
                .filter(row -> row.operationId().equals(obicna.getId())).findFirst().orElseThrow();
        assertThat(groupRow.groupName()).startsWith("Štancovanje");
        assertThat(groupRow.groupMembers()).hasSize(2);
        // The conditional row points at the row of its trigger — the group's.
        var secenjeRow = operations.stream()
                .filter(row -> row.operationId().equals(secenje.getId())).findFirst().orElseThrow();
        assertThat(secenjeRow.triggerOperationIds()).containsExactly(obicna.getId());
        assertThat(secenjeRow.needed()).isTrue();
        assertThat(operations.stream().filter(row -> row.operationId().equals(pakovanje.getId())))
                .allMatch(row -> row.triggerOperationIds() == null && row.groupName() == null);

        service.assign(requestId, processor.getId(), null);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        "supervisor", "n/a", List.of(new SimpleGrantedAuthority("ROLE_supervisor"))));
        Long itemId = service.getDetail(requestId, processor.getId()).items().get(0).line().itemId();

        // Two machines of one group are one decision, not two.
        assertThatThrownBy(() -> service.saveDraft(requestId, processor.getId(), answer(itemId,
                decided(pakovanje.getId(), true), decided(obicna.getId(), true),
                decided(hico.getId(), true), decided(secenje.getId(), true))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("više puta");

        // Sečenje without štancovanje is refused.
        assertThatThrownBy(() -> service.saveDraft(requestId, processor.getId(), answer(itemId,
                decided(pakovanje.getId(), true), decided(obicna.getId(), false),
                decided(secenje.getId(), true))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("ide samo uz");

        // Both off is a consistent answer, and it reads back that way.
        var saved = service.saveDraft(requestId, processor.getId(), answer(itemId,
                decided(pakovanje.getId(), true), decided(obicna.getId(), false),
                decided(secenje.getId(), false)));
        assertThat(saved.items().get(0).operations())
                .filteredOn(row -> !row.operationId().equals(pakovanje.getId()))
                .noneMatch(ProductionOrderScopeOperationResponse::needed);

        // "Predaj" from the queue: save a draft, then hand over exactly what it reads back.
        service.saveDraft(requestId, processor.getId(), answer(itemId,
                decided(pakovanje.getId(), true), decided(obicna.getId(), true),
                decided(secenje.getId(), true)));
        var readBack = service.getDetail(requestId, processor.getId()).items().get(0).operations();
        var submitted = service.submit(requestId, processor.getId(), answer(itemId,
                readBack.stream().map(row -> decided(row.operationId(), row.needed()))
                        .toArray(ProductionOrderScopeResultRequest.Operation[]::new)));
        assertThat(submitted.items().get(0).operations()).allMatch(ProductionOrderScopeOperationResponse::needed);

        // V100 — the condition on the WHOLE group points at the same one row.
        operationService.setDependencies(secenje.getId(), List.of(), List.of(groupId));
        assertThat(service.getDetail(requestId, processor.getId()).items().get(0).operations())
                .filteredOn(row -> row.operationId().equals(secenje.getId()))
                .singleElement()
                .satisfies(row -> assertThat(row.triggerOperationIds()).containsExactly(obicna.getId()));
    }
}
