package com.aleksandarparipovic.marel_app;

import com.aleksandarparipovic.marel_app.common.ConflictException;
import com.aleksandarparipovic.marel_app.operation.Operation;
import com.aleksandarparipovic.marel_app.operation.repository.OperationRepository;
import com.aleksandarparipovic.marel_app.product.Product;
import com.aleksandarparipovic.marel_app.product.repository.ProductRepository;
import com.aleksandarparipovic.marel_app.product_variant.ProductVariant;
import com.aleksandarparipovic.marel_app.product_variant.ProductVariantRepository;
import com.aleksandarparipovic.marel_app.production_order.OrderMismatchService;
import com.aleksandarparipovic.marel_app.production_order.ProductionOrder;
import com.aleksandarparipovic.marel_app.production_order.ProductionOrderService;
import com.aleksandarparipovic.marel_app.production_order.ProductionOrderStatus;
import com.aleksandarparipovic.marel_app.production_order.dto.LineItemAddRequest;
import com.aleksandarparipovic.marel_app.production_order.dto.LineItemSubstitutionRequest;
import com.aleksandarparipovic.marel_app.production_order.dto.ProductionOrderDetailDto;
import com.aleksandarparipovic.marel_app.production_order.dto.ProductionOrderLineItemDto;
import com.aleksandarparipovic.marel_app.production_order.dto.WorkReassignRequest;
import com.aleksandarparipovic.marel_app.production_order.dto.WorkReassignResult;
import com.aleksandarparipovic.marel_app.production_order.repository.ProductionOrderRepository;
import com.aleksandarparipovic.marel_app.production_order_line_item.ProductionOrderLineItem;
import com.aleksandarparipovic.marel_app.production_order_line_item.repository.ProductionOrderLineItemRepository;
import com.aleksandarparipovic.marel_app.production_order_progress.OrderProgressQueryRepository;
import com.aleksandarparipovic.marel_app.production_order_progress.OrderProgressService;
import com.aleksandarparipovic.marel_app.support.AbstractIntegrationTest;
import com.aleksandarparipovic.marel_app.support.PayrollScenarioFixture;
import com.aleksandarparipovic.marel_app.user.User;
import com.aleksandarparipovic.marel_app.user.UserAccountStatus;
import com.aleksandarparipovic.marel_app.user.UserRepository;
import com.aleksandarparipovic.marel_app.role.Role;
import com.aleksandarparipovic.marel_app.role.RoleRepository;
import com.aleksandarparipovic.marel_app.work_log.WorkLog;
import com.aleksandarparipovic.marel_app.work_shift.WorkShift;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The two answers to "the karton and the order disagree": moving mis-booked
 * work onto the order it belongs to, and closing a variant shortfall by
 * splitting a line into "what stays" and "the remainder in another variant".
 *
 * <p>End to end through the services, against real rows, because both actions
 * exist to preserve things the database cannot see broken: a substitution must
 * keep the original line's ID (the submitted razrada hangs off it), and a move
 * must shift pieces between orders without touching anything payroll reads.
 *
 * <p>Transactional for the same reason {@link OrderProgressIT} is: the payroll
 * fixture writes scheme rows that must not leak into the shared container.
 */
@Transactional
class OrderMismatchAndSubstitutionIT extends AbstractIntegrationTest {

    private static final AtomicInteger COUNTER = new AtomicInteger();

    @Autowired private OrderMismatchService mismatchService;
    @Autowired private ProductionOrderService orderService;
    @Autowired private OrderProgressService progressService;
    @Autowired private OrderProgressQueryRepository progressQueryRepository;
    @Autowired private PayrollScenarioFixture fixture;
    @Autowired private ProductRepository productRepository;
    @Autowired private ProductVariantRepository variantRepository;
    @Autowired private OperationRepository operationRepository;
    @Autowired private ProductionOrderRepository orderRepository;
    @Autowired private ProductionOrderLineItemRepository lineItemRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private RoleRepository roleRepository;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private jakarta.persistence.EntityManager entityManager;

    // ── Moving mis-booked work ──────────────────────────────────────────────

    @Test
    @DisplayName("reassign moves the chosen logs onto the target order, pieces and all")
    void reassignMovesLogs() {
        Product product = aProduct("Krojenje");
        Operation operation = operationOf(product, "Krojenje");
        ProductionOrder wrong = anOrder(aProduct("Presovanje"), 10, null);
        ProductionOrder right = anOrder(product, 10, null);
        WorkLog first = recordWork(wrong, operation, 4);
        WorkLog second = recordWork(wrong, operation, 3);

        WorkReassignResult result = mismatchService.reassign(wrong.getId(),
                new WorkReassignRequest(right.getId(), List.of(first.getId(), second.getId())));

        assertThat(result.movedCount()).isEqualTo(2);
        assertThat(result.movedPieces()).isEqualTo(7);
        assertThat(result.targetOrderCode()).isEqualTo(right.getCode());
        // The asserts below read through JDBC; push the entity writes down first.
        entityManager.flush();
        assertThat(jdbc.queryForList(
                "SELECT production_order_id FROM work_logs WHERE id IN (?, ?)",
                Long.class, first.getId(), second.getId()))
                .containsOnly(right.getId());
        // Nothing payroll reads moved with it.
        assertThat(jdbc.queryForObject(
                "SELECT operation_id FROM work_logs WHERE id = ?", Long.class, first.getId()))
                .isEqualTo(operation.getId());
    }

    @Test
    @DisplayName("reassign refuses a closed target, and logs that are not the order's")
    void reassignRefusesWhatItMust() {
        Product product = aProduct("Krojenje");
        Operation operation = operationOf(product, "Krojenje");
        ProductionOrder source = anOrder(product, 10, null);
        ProductionOrder closed = anOrder(product, 10, null);
        ProductionOrder other = anOrder(product, 10, null);
        WorkLog log = recordWork(source, operation, 4);
        WorkLog foreign = recordWork(other, operation, 2);
        closed.setStatus(ProductionOrderStatus.DELIVERED);
        orderRepository.save(closed);

        assertThatThrownBy(() -> mismatchService.reassign(source.getId(),
                new WorkReassignRequest(closed.getId(), List.of(log.getId()))))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("zatvoren");

        assertThatThrownBy(() -> mismatchService.reassign(source.getId(),
                new WorkReassignRequest(source.getId(), List.of(log.getId()))))
                .isInstanceOf(ConflictException.class);

        assertThatThrownBy(() -> mismatchService.reassign(source.getId(),
                new WorkReassignRequest(anOrder(product, 5, null).getId(), List.of(foreign.getId()))))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("ne pripadaju");
    }

    @Test
    @DisplayName("the drill-down lists the order's logs of that operation, newest first")
    void drillDownListsLogs() {
        Product product = aProduct("Krojenje");
        Operation operation = operationOf(product, "Krojenje");
        ProductionOrder order = anOrder(product, 10, null);
        recordWork(order, operation, 4);
        recordWork(order, operation, 3);
        recordWork(anOrder(product, 10, null), operation, 9); // somebody else's

        var rows = mismatchService.logsFor(order.getId(), operation.getId());

        assertThat(rows).hasSize(2);
        assertThat(rows).allSatisfy(row -> {
            assertThat(row.employeeName()).isNotBlank();
            assertThat(row.workDate()).isNotNull();
        });
        assertThat(rows.stream().mapToInt(r -> r.quantity()).sum()).isEqualTo(7);
    }

    // ── The boards' "neslaganja" question ───────────────────────────────────

    @Test
    @DisplayName("the board sees out-of-scope work on open scoped orders, per owner when asked")
    void boardSeesMismatches() {
        User owner = newUser("komercijala");
        Product product = aProduct("Krojenje", "Ukras");
        ProductionOrder scoped = anOrder(product, 10, owner);
        agreeScope(scoped, "Krojenje");
        recordWork(scoped, operationOf(product, "Krojenje"), 4);   // in scope
        recordWork(scoped, operationOf(product, "Ukras"), 25);     // outside it

        // An order with NO submitted razrada is "bez razrade", not a mismatch.
        ProductionOrder unscoped = anOrder(product, 10, owner);
        recordWork(unscoped, operationOf(product, "Ukras"), 5);

        var all = progressQueryRepository.findOutOfScopeWorkAcrossOpenOrders(null, 100);
        assertThat(all).anySatisfy(row -> {
            assertThat(row.getOrderId()).isEqualTo(scoped.getId());
            assertThat(row.getOperationName()).isEqualTo("Ukras");
            assertThat(row.getDonePieces()).isEqualTo(25);
        });
        assertThat(all).noneMatch(row -> row.getOrderId().equals(unscoped.getId()));

        assertThat(progressQueryRepository.countOrdersWithOutOfScopeWork(owner.getId())).isEqualTo(1);
        assertThat(progressQueryRepository.findOutOfScopeWorkAcrossOpenOrders(newUser("drugi").getId(), 100))
                .noneMatch(row -> row.getOrderId().equals(scoped.getId()));
    }

    // ── Adding and growing a line without the whole-order save ──────────────

    @Test
    @DisplayName("addLineItem appends a line, and razrada already submitted keeps counting")
    void addLineItemAppends() {
        Product product = aProduct("Krojenje");
        ProductionOrder order = anOrder(product, 10, null);
        agreeScope(order, "Krojenje");
        recordWork(order, operationOf(product, "Krojenje"), 5);
        assertThat(progressService.forOrder(order.getId()).donePieces()).isEqualTo(5);

        Product newcomer = aProduct("Presovanje");
        ProductionOrderDetailDto detail = orderService.addLineItem(order.getId(),
                new LineItemAddRequest(newcomer.getId(), null, null, 7, null, "hitno", null, null));

        assertThat(detail.lineItems()).hasSize(2);
        ProductionOrderLineItemDto added = detail.lineItems().stream()
                .filter(li -> li.productId().equals(newcomer.getId())).findFirst().orElseThrow();
        assertThat(added.quantities()).singleElement()
                .satisfies(q -> assertThat(q.quantity()).isEqualTo(7));
        // The untouched line kept its id, so the razrada against it still counts.
        assertThat(progressService.forOrder(order.getId()).donePieces()).isEqualTo(5);
        assertThat(progressService.forOrder(order.getId()).scopeDefined()).isTrue();
    }

    @Test
    @DisplayName("addLineItem with a merge target grows the matching line instead")
    void addLineItemMerges() {
        Product product = aProduct("Krojenje");
        ProductionOrder order = anOrder(product, 10, null);
        Long lineId = lineItemRepository
                .findByProductionOrder_IdAndIsActiveIsTrueOrderByLineOrderAsc(order.getId())
                .get(0).getId();

        ProductionOrderDetailDto detail = orderService.addLineItem(order.getId(),
                new LineItemAddRequest(product.getId(), null, null, 4, null, null, null, lineId));

        ProductionOrderLineItemDto line = detail.lineItems().stream()
                .filter(li -> li.id().equals(lineId)).findFirst().orElseThrow();
        // The growth arrives as a NEW partial-quantity row on the same line.
        assertThat(line.quantities().stream().mapToInt(q -> q.quantity()).sum()).isEqualTo(4);
        assertThat(lineItemRepository.findById(lineId).orElseThrow().getQuantity()).isEqualTo(14);

        // A merge target that does not match the product is refused.
        Product other = aProduct("Presovanje");
        assertThatThrownBy(() -> orderService.addLineItem(order.getId(),
                new LineItemAddRequest(other.getId(), null, null, 1, null, null, null, lineId)))
                .isInstanceOf(ConflictException.class);
    }

    // ── The substitute variant ──────────────────────────────────────────────

    @Test
    @DisplayName("a substitution keeps the original line, reduced, and the remainder points back at it")
    void substitutionSplitsTheLine() {
        Product product = aProduct("Krojenje");
        ProductVariant ordered = aVariant(product, "Prohrom");
        ProductVariant fallback = aVariant(product, "Aluminijum");
        ProductionOrder order = anOrder(product, 10, null);
        ProductionOrderLineItem line = lineItemRepository
                .findByProductionOrder_IdAndIsActiveIsTrueOrderByLineOrderAsc(order.getId()).get(0);
        line.setProductVariant(ordered);
        line.setSubstitutionAllowed(true);
        lineItemRepository.save(line);
        jdbc.update("INSERT INTO production_order_line_item_quantities "
                        + "(production_order_line_item_id, order_quantity, quantity, delivery_deadline, is_active) "
                        + "VALUES (?, 1, 6, '2031-03-01', true), (?, 2, 4, '2031-04-01', true)",
                line.getId(), line.getId());

        ProductionOrderDetailDto detail = orderService.substituteLineItem(order.getId(), line.getId(),
                new LineItemSubstitutionRequest(3, fallback.getId(), "nije stiglo"));

        assertThat(detail.lineItems()).hasSize(2);

        ProductionOrderLineItemDto kept = detail.lineItems().stream()
                .filter(li -> li.id().equals(line.getId())).findFirst().orElseThrow();
        assertThat(kept.productVariantId()).isEqualTo(ordered.getId());
        assertThat(kept.quantities().stream().mapToInt(q -> q.quantity()).sum()).isEqualTo(3);

        ProductionOrderLineItemDto remainder = detail.lineItems().stream()
                .filter(li -> !li.id().equals(line.getId())).findFirst().orElseThrow();
        assertThat(remainder.productVariantId()).isEqualTo(fallback.getId());
        assertThat(remainder.substitutedFromLineItemId()).isEqualTo(line.getId());
        assertThat(remainder.substitutedFromLabel()).isEqualTo("Prohrom");
        assertThat(remainder.substitutionNote()).isEqualTo("nije stiglo");
        assertThat(remainder.substitutionAllowed()).isTrue();
        assertThat(remainder.quantities()).singleElement().satisfies(q -> {
            assertThat(q.quantity()).isEqualTo(7);
            // The remainder was the part that was not going to make the LAST date.
            assertThat(q.deliveryDeadline()).isEqualTo(LocalDate.of(2031, 4, 1));
        });

        // 10 = 3 + 7, reduced from the end: the first partial kept 3, the second went whole.
        assertThat(jdbc.queryForList(
                "SELECT quantity FROM production_order_line_item_quantities "
                        + "WHERE production_order_line_item_id = ? AND is_active ORDER BY order_quantity",
                Integer.class, line.getId()))
                .containsExactly(3);
    }

    @Test
    @DisplayName("a substitution is refused without the line's permission, or without a real remainder")
    void substitutionGuards() {
        Product product = aProduct("Krojenje");
        ProductVariant ordered = aVariant(product, "Prohrom");
        ProductVariant fallback = aVariant(product, "Aluminijum");
        ProductionOrder order = anOrder(product, 10, null);
        ProductionOrderLineItem line = lineItemRepository
                .findByProductionOrder_IdAndIsActiveIsTrueOrderByLineOrderAsc(order.getId()).get(0);
        line.setProductVariant(ordered);
        lineItemRepository.save(line);

        assertThatThrownBy(() -> orderService.substituteLineItem(order.getId(), line.getId(),
                new LineItemSubstitutionRequest(3, fallback.getId(), null)))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("nije dozvoljena");

        line.setSubstitutionAllowed(true);
        lineItemRepository.save(line);

        assertThatThrownBy(() -> orderService.substituteLineItem(order.getId(), line.getId(),
                new LineItemSubstitutionRequest(10, fallback.getId(), null)))
                .isInstanceOf(ConflictException.class);

        assertThatThrownBy(() -> orderService.substituteLineItem(order.getId(), line.getId(),
                new LineItemSubstitutionRequest(3, ordered.getId(), null)))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("razlikuje");
    }

    // ── Fixtures (the OrderProgressIT patterns) ─────────────────────────────

    private Product aProduct(String... operationNames) {
        Product product = new Product();
        product.setProductName("Mismatch proizvod " + COUNTER.incrementAndGet());
        product.setActive(true);
        Product saved = productRepository.save(product);
        for (String name : operationNames) {
            Operation operation = new Operation();
            operation.setProduct(saved);
            operation.setOpName(name);
            operation.setUnitsPerProduct(1);
            operation.setNormRequired(false);
            operationRepository.save(operation);
        }
        return saved;
    }

    private ProductVariant aVariant(Product product, String label) {
        return variantRepository.save(ProductVariant.builder()
                .product(product)
                .label(label)
                .signature("test-" + COUNTER.incrementAndGet() + "-" + System.nanoTime())
                .build());
    }

    private Operation operationOf(Product product, String name) {
        return operationRepository.findByProductIdAndArchivedAtIsNull(product.getId()).stream()
                .filter(operation -> name.equals(operation.getOpName()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("No operation " + name));
    }

    private ProductionOrder anOrder(Product product, int quantity, User owner) {
        int n = COUNTER.incrementAndGet();
        ProductionOrder order = orderRepository.save(ProductionOrder.builder()
                .code("MIS-" + n + "-" + System.nanoTime())
                .name("Nalog " + n)
                .status(ProductionOrderStatus.CREATED)
                .testingRequired(false)
                .isHighPriority(false)
                .isAnnounced(false)
                .hasSuccessiveDeliveries(false)
                .isActive(true)
                .user(owner)
                .build());

        ProductionOrderLineItem item = new ProductionOrderLineItem();
        item.setProductionOrder(order);
        item.setProduct(product);
        item.setQuantity(quantity);
        item.setLineOrder(1);
        item.setIsActive(true);
        lineItemRepository.save(item);
        return order;
    }

    /** Submits a razrada that needs ONE of each named operation per assembly. */
    private void agreeScope(ProductionOrder order, String... neededOperations) {
        Long supervisorId = newUser("razrada").getId();
        for (ProductionOrderLineItem line : lineItemRepository
                .findByProductionOrder_IdAndIsActiveIsTrueOrderByLineOrderAsc(order.getId())) {
            Long requestId = jdbc.queryForObject("""
                    INSERT INTO production_order_scope_requests
                        (production_order_id, scope, status, result_state, internal,
                         created_by, processed_by, processed_at)
                    VALUES (?, 'LINE_ITEM', 'COMPLETED', 'SUBMITTED', true, ?, ?, now())
                    RETURNING id
                    """, Long.class, order.getId(), supervisorId, supervisorId);
            Long itemId = jdbc.queryForObject("""
                    INSERT INTO production_order_scope_request_items
                        (request_id, production_order_line_item_id)
                    VALUES (?, ?)
                    RETURNING id
                    """, Long.class, requestId, line.getId());
            int lineOrder = 1;
            for (String name : neededOperations) {
                Operation operation = operationOf(line.getProduct(), name);
                jdbc.update("""
                        INSERT INTO production_order_scope_request_operations
                            (request_item_id, operation_id, operation_name, line_order,
                             needed, units_per_product_snapshot, units_per_product_value)
                        VALUES (?, ?, ?, ?, true, 1, 1)
                        """, itemId, operation.getId(), name, lineOrder++);
            }
        }
    }

    /** One work log against this order and operation, with the pieces on it. */
    private WorkLog recordWork(ProductionOrder order, Operation operation, int quantity) {
        PayrollScenarioFixture.Scenario scenario = fixture.scenario().build();
        WorkShift shift = fixture.workShift(
                scenario.employee(), LocalDate.of(2031, 2, 1 + (COUNTER.incrementAndGet() % 27)), 6, 480);
        WorkLog log = fixture.workLog(shift, operation, scenario.workCategory(), 0, 60, quantity);
        jdbc.update("UPDATE work_logs SET production_order_id = ? WHERE id = ?", order.getId(), log.getId());
        // The JDBC write above is invisible to the shared persistence context,
        // and the services under test read the ENTITY — refresh closes the gap.
        entityManager.refresh(log);
        return log;
    }

    private User newUser(String prefix) {
        int n = COUNTER.incrementAndGet();
        Role role = roleRepository.findAll().stream().findFirst().orElseThrow();
        return userRepository.save(User.builder()
                .username(prefix + "-" + n + "-" + System.nanoTime())
                .passwordHash("x")
                .firstName("Test")
                .lastName(prefix + n)
                .emailAddress(prefix + n + "-" + System.nanoTime() + "@example.rs")
                .role(role)
                .accountStatus(UserAccountStatus.ACTIVE)
                .active(true)
                .build());
    }
}
