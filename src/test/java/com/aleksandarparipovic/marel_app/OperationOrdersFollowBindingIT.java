package com.aleksandarparipovic.marel_app;

import com.aleksandarparipovic.marel_app.operation.Operation;
import com.aleksandarparipovic.marel_app.operation.OperationDetailService;
import com.aleksandarparipovic.marel_app.operation.OperationService;
import com.aleksandarparipovic.marel_app.operation.dto.OperationOrderCountsDto;
import com.aleksandarparipovic.marel_app.operation.dto.OperationOrderUsageRow;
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
import com.aleksandarparipovic.marel_app.support.AbstractIntegrationTest;
import com.aleksandarparipovic.marel_app.support.PayrollScenarioFixture;
import com.aleksandarparipovic.marel_app.variant_attribute.VariantAttribute;
import com.aleksandarparipovic.marel_app.variant_attribute.VariantAttributeOption;
import com.aleksandarparipovic.marel_app.variant_attribute.VariantAttributeOptionRepository;
import com.aleksandarparipovic.marel_app.variant_attribute.VariantAttributeRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The operation page lists only the order LINES the operation applies to.
 *
 * <p>An operation bound to "Navrtka: PA" is not done on a line ordering the
 * Prohrom nut, so that line is not one of its orders — not in the table, not
 * in the head's counts. The rule is the binding rule used everywhere else: a
 * bound operation applies when EVERY value it is bound to is among the line
 * variant's values; an unbound one applies to every line; a line with no
 * variant stays, because nobody can say it does not need the operation.
 */
@Transactional
class OperationOrdersFollowBindingIT extends AbstractIntegrationTest {

    private static final AtomicInteger COUNTER = new AtomicInteger();

    @Autowired private OperationDetailService operationDetailService;
    @Autowired private OperationService operationService;
    @Autowired private ProductVariantService variantService;
    @Autowired private PayrollScenarioFixture fixture;
    @Autowired private ProductRepository productRepository;
    @Autowired private ProductTypeRepository typeRepository;
    @Autowired private ProductFamilyRepository familyRepository;
    @Autowired private VariantAttributeRepository attributeRepository;
    @Autowired private VariantAttributeOptionRepository optionRepository;
    @Autowired private ProductionOrderRepository orderRepository;
    @Autowired private ProductionOrderLineItemRepository lineItemRepository;
    @Autowired private ProductVariantRepository variantRepository;

    private PayrollScenarioFixture.Scenario scenario;
    private Product product;
    private VariantAttributeOption pa;
    private VariantAttributeOption prohrom;
    private VariantAttributeOption geomet;
    private VariantAttributeOption obican;

    @BeforeEach
    void typedProduct() {
        scenario = fixture.scenario().build();
        ProductFamily family = familyRepository.saveAndFlush(
                ProductFamily.builder().name("IT-Fam-opbind-" + System.nanoTime()).build());
        ProductType type = typeRepository.saveAndFlush(ProductType.builder()
                .family(family)
                .name("IT-Tip-opbind-" + System.nanoTime())
                .code("ITOB" + COUNTER.incrementAndGet())
                .build());
        VariantAttribute navrtka = attributeRepository.saveAndFlush(VariantAttribute.builder()
                .productType(type).name("Navrtka").required(true).build());
        VariantAttribute sraf = attributeRepository.saveAndFlush(VariantAttribute.builder()
                .productType(type).name("Šraf").required(false).build());
        pa = optionRepository.saveAndFlush(VariantAttributeOption.builder().attribute(navrtka).value("PA").build());
        prohrom = optionRepository.saveAndFlush(VariantAttributeOption.builder().attribute(navrtka).value("Prohrom").build());
        geomet = optionRepository.saveAndFlush(VariantAttributeOption.builder().attribute(sraf).value("Geomet").build());
        obican = optionRepository.saveAndFlush(VariantAttributeOption.builder().attribute(sraf).value("Običan").build());

        product = fixture.product("IT-Proizvod-opbind-" + System.nanoTime());
        product.setProductType(type);
        product = productRepository.saveAndFlush(product);
    }

    private Long variantOf(Long... optionIds) {
        ProductVariantCreateRequest request = new ProductVariantCreateRequest();
        request.setOptionIds(List.of(optionIds));
        return variantService.create(product.getId(), request).getId();
    }

    private ProductionOrder order() {
        int n = COUNTER.incrementAndGet();
        return orderRepository.save(ProductionOrder.builder()
                .code("OB-" + n + "-" + System.nanoTime())
                .name("Nalog " + n)
                .status(ProductionOrderStatus.CREATED)
                .testingRequired(false)
                .isHighPriority(false)
                .isAnnounced(false)
                .hasSuccessiveDeliveries(false)
                .isActive(true)
                .build());
    }

    private void line(ProductionOrder order, int lineOrder, Long variantId) {
        ProductionOrderLineItem item = new ProductionOrderLineItem();
        item.setProductionOrder(order);
        item.setProduct(product);
        item.setQuantity(10 * lineOrder);
        item.setLineOrder(lineOrder);
        item.setIsActive(true);
        if (variantId != null) {
            item.setProductVariant(variantRepository.findById(variantId).orElseThrow());
        }
        lineItemRepository.saveAndFlush(item);
    }

    private Operation operation(Long... boundOptionIds) {
        Operation operation = fixture.operation(product, scenario.workCategory(), 40);
        if (boundOptionIds.length > 0) {
            operationService.setBinding(operation.getId(), List.of(boundOptionIds));
        }
        return operation;
    }

    private List<OperationOrderUsageRow> lines(Operation operation) {
        return operationDetailService
                .getProductionOrders(operation.getId(), null, null, null, 0, 50, true)
                .getContent();
    }

    @Test
    @DisplayName("a bound operation keeps only the lines whose variant carries its values, and lines with no variant")
    void boundOperationKeepsMatchingLines() {
        Long paGeomet = variantOf(pa.getId(), geomet.getId());
        Long prohromGeomet = variantOf(prohrom.getId(), geomet.getId());

        ProductionOrder mixed = order();
        line(mixed, 1, paGeomet);
        line(mixed, 2, prohromGeomet);
        line(mixed, 3, null);
        ProductionOrder otherNutOnly = order();
        line(otherNutOnly, 1, prohromGeomet);

        Operation onPa = operation(pa.getId());
        assertThat(lines(onPa)).extracting(OperationOrderUsageRow::orderedQuantity)
                .containsExactlyInAnyOrder(10, 30);
        OperationOrderCountsDto counts = operationDetailService.getOrderCounts(onPa.getId());
        // The order that only orders the Prohrom nut is not one of this operation's orders.
        assertThat(counts.activeProduction()).isEqualTo(1);
        assertThat(counts.allProduction()).isEqualTo(1);

        // Bound to two values: the variant must carry BOTH — PA with Geomet does not carry Običan.
        Operation onPaObican = operation(pa.getId(), obican.getId());
        assertThat(lines(onPaObican)).extracting(OperationOrderUsageRow::orderedQuantity)
                .containsExactly(30);

        // Unbound: every line of the product.
        Operation everywhere = operation();
        assertThat(lines(everywhere)).hasSize(4);
        assertThat(operationDetailService.getOrderCounts(everywhere.getId()).activeProduction()).isEqualTo(2);
    }

    @Test
    @DisplayName("archiving waits only for orders whose lines the operation applies to")
    void archiveBlockersFollowTheBinding() {
        Long paGeomet = variantOf(pa.getId(), geomet.getId());
        Long prohromGeomet = variantOf(prohrom.getId(), geomet.getId());

        ProductionOrder otherNutOnly = order();
        line(otherNutOnly, 1, prohromGeomet);
        Operation onPa = operation(pa.getId());

        // An open order that only orders the Prohrom nut owes the PA operation nothing.
        assertThat(operationDetailService.getArchiveBlockers(onPa.getId())).isEmpty();

        ProductionOrder paOrder = order();
        line(paOrder, 1, paGeomet);
        line(paOrder, 2, paGeomet);
        List<String> blockers = operationDetailService.getArchiveBlockers(onPa.getId());
        // Only the PA order holds it back (one sentence per line, as before).
        assertThat(blockers).isNotEmpty()
                .allMatch(b -> b.contains(paOrder.getCode()))
                .noneMatch(b -> b.contains(otherNutOnly.getCode()));

        // The unbound operation still waits for both orders.
        Operation everywhere = operation();
        assertThat(operationDetailService.getArchiveBlockers(everywhere.getId()))
                .anyMatch(b -> b.contains(otherNutOnly.getCode()))
                .anyMatch(b -> b.contains(paOrder.getCode()));
    }
}
