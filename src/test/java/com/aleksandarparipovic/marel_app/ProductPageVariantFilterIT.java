package com.aleksandarparipovic.marel_app;

import com.aleksandarparipovic.marel_app.operation.Operation;
import com.aleksandarparipovic.marel_app.operation.OperationService;
import com.aleksandarparipovic.marel_app.operation.dto.OperationDto;
import com.aleksandarparipovic.marel_app.product.Product;
import com.aleksandarparipovic.marel_app.product.ProductService;
import com.aleksandarparipovic.marel_app.product.dto.ProductProductionOrderRow;
import com.aleksandarparipovic.marel_app.product.dto.ProductSampleOrderRow;
import com.aleksandarparipovic.marel_app.product.repository.ProductRepository;
import com.aleksandarparipovic.marel_app.product_family.ProductFamily;
import com.aleksandarparipovic.marel_app.product_family.ProductFamilyRepository;
import com.aleksandarparipovic.marel_app.product_type.ProductType;
import com.aleksandarparipovic.marel_app.product_type.ProductTypeRepository;
import com.aleksandarparipovic.marel_app.product_variant.ProductVariantService;
import com.aleksandarparipovic.marel_app.product_variant.dto.ProductVariantDtos.ProductVariantCreateRequest;
import com.aleksandarparipovic.marel_app.production_order.ProductionOrder;
import com.aleksandarparipovic.marel_app.production_order.ProductionOrderStatus;
import com.aleksandarparipovic.marel_app.production_order.repository.ProductionOrderRepository;
import com.aleksandarparipovic.marel_app.production_order_line_item.ProductionOrderLineItem;
import com.aleksandarparipovic.marel_app.production_order_line_item.repository.ProductionOrderLineItemRepository;
import com.aleksandarparipovic.marel_app.sample_order.SampleOrder;
import com.aleksandarparipovic.marel_app.sample_order.repository.SampleOrderRepository;
import com.aleksandarparipovic.marel_app.sample_order_line_item.SampleOrderLineItem;
import com.aleksandarparipovic.marel_app.sample_order_line_item.repository.SampleOrderLineItemRepository;
import com.aleksandarparipovic.marel_app.support.AbstractIntegrationTest;
import com.aleksandarparipovic.marel_app.support.PayrollScenarioFixture;
import com.aleksandarparipovic.marel_app.variant_attribute.VariantAttribute;
import com.aleksandarparipovic.marel_app.variant_attribute.VariantAttributeOption;
import com.aleksandarparipovic.marel_app.variant_attribute.VariantAttributeOptionRepository;
import com.aleksandarparipovic.marel_app.variant_attribute.VariantAttributeRepository;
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
 * The product page filtered by ONE chosen variant: the operations table keeps
 * the unbound operations plus those whose every binding value the variant
 * carries, and the two order tables keep only the lines ordering that variant.
 * Unfiltered, the page stays the product's full registry — and each order row
 * now names its line's variant so the table can say which one it orders.
 */
@Transactional
class ProductPageVariantFilterIT extends AbstractIntegrationTest {

    private static final AtomicInteger COUNTER = new AtomicInteger();

    @Autowired private ProductService productService;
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
    @Autowired private SampleOrderRepository sampleOrderRepository;
    @Autowired private SampleOrderLineItemRepository sampleLineRepository;
    @Autowired private com.aleksandarparipovic.marel_app.product_variant.ProductVariantRepository variantRepository;

    private VariantAttributeOption pa;
    private VariantAttributeOption prohrom;

    private Product typedProduct() {
        ProductFamily family = familyRepository.saveAndFlush(
                ProductFamily.builder().name("IT-Fam-pagefilter-" + System.nanoTime()).build());
        ProductType type = typeRepository.saveAndFlush(ProductType.builder()
                .family(family)
                .name("IT-Tip-pagefilter-" + System.nanoTime())
                .code("ITPF" + COUNTER.incrementAndGet())
                .build());
        VariantAttribute navrtka = attributeRepository.saveAndFlush(VariantAttribute.builder()
                .productType(type).name("Navrtka").build());
        pa = optionRepository.saveAndFlush(VariantAttributeOption.builder()
                .attribute(navrtka).value("PA").build());
        prohrom = optionRepository.saveAndFlush(VariantAttributeOption.builder()
                .attribute(navrtka).value("Prohrom").build());

        Product product = fixture.product("IT-Proizvod-pagefilter-" + System.nanoTime());
        product.setProductType(type);
        return productRepository.saveAndFlush(product);
    }

    private Long variantOf(Product product, Long... optionIds) {
        ProductVariantCreateRequest request = new ProductVariantCreateRequest();
        request.setOptionIds(List.of(optionIds));
        return variantService.create(product.getId(), request).getId();
    }

    private ProductionOrder productionOrder(Product product, Long variantId) {
        int n = COUNTER.incrementAndGet();
        ProductionOrder order = orderRepository.save(ProductionOrder.builder()
                .code("PF-" + n + "-" + System.nanoTime())
                .name("Nalog " + n)
                .status(ProductionOrderStatus.CREATED)
                .testingRequired(false)
                .isHighPriority(false)
                .isAnnounced(false)
                .hasSuccessiveDeliveries(false)
                .isActive(true)
                .build());
        ProductionOrderLineItem item = new ProductionOrderLineItem();
        item.setProductionOrder(order);
        item.setProduct(product);
        item.setQuantity(5);
        item.setLineOrder(1);
        item.setIsActive(true);
        if (variantId != null) {
            item.setProductVariant(variantRepository.findById(variantId).orElseThrow());
        }
        lineItemRepository.saveAndFlush(item);
        return order;
    }

    private SampleOrder sampleOrder(Product product, Long variantId) {
        int n = COUNTER.incrementAndGet();
        SampleOrder order = sampleOrderRepository.save(SampleOrder.builder()
                .code("UZ-PF-" + n + "-" + System.nanoTime())
                .name("Uzorci " + n)
                .creationDate(LocalDate.now())
                .deadlineDate(LocalDate.now().plusDays(7))
                .status("CREATED")
                .isActive(true)
                .build());
        SampleOrderLineItem line = new SampleOrderLineItem();
        line.setSampleOrder(order);
        line.setProduct(product);
        line.setQuantity(3);
        line.setOrderLine(1);
        line.setIsActive(true);
        if (variantId != null) {
            line.setProductVariant(variantRepository.findById(variantId).orElseThrow());
        }
        sampleLineRepository.saveAndFlush(line);
        return order;
    }

    @Test
    @DisplayName("the operations table filtered by a variant keeps the unbound plus the matching-bound")
    void operationsFollowTheVariant() {
        PayrollScenarioFixture.Scenario scenario = fixture.scenario().build();
        Product product = typedProduct();
        Operation livenje = fixture.operation(product, scenario.workCategory(), 40);
        Operation montazaPa = fixture.operation(product, scenario.workCategory(), 50);
        Operation montazaProhrom = fixture.operation(product, scenario.workCategory(), 60);
        operationService.setBinding(montazaPa.getId(), List.of(pa.getId()));
        operationService.setBinding(montazaProhrom.getId(), List.of(prohrom.getId()));
        Long vPa = variantOf(product, pa.getId());

        List<OperationDto> all = productService.getProductOperations(
                product.getId(), null, null, null, null);
        assertThat(all).extracting(OperationDto::getId)
                .containsExactlyInAnyOrder(livenje.getId(), montazaPa.getId(), montazaProhrom.getId());

        List<OperationDto> filtered = productService.getProductOperations(
                product.getId(), null, null, null, vPa);
        assertThat(filtered).extracting(OperationDto::getId)
                .containsExactlyInAnyOrder(livenje.getId(), montazaPa.getId());
    }

    @Test
    @DisplayName("a variant of another product is refused, not answered with an empty page")
    void foreignVariantIsRefused() {
        Product product = typedProduct();
        Long vPa = variantOf(product, pa.getId());
        Product other = fixture.product("IT-Drugi-proizvod-" + System.nanoTime());

        assertThatThrownBy(() -> productService.getProductOperations(
                other.getId(), null, null, null, vPa))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> productService.getProductProductionOrders(
                other.getId(), null, null, null, vPa))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("the order tables name each line's variant, and filter down to one")
    void orderRowsCarryAndFilterByVariant() {
        Product product = typedProduct();
        Long vPa = variantOf(product, pa.getId());
        Long vProhrom = variantOf(product, prohrom.getId());

        ProductionOrder paOrder = productionOrder(product, vPa);
        ProductionOrder prohromOrder = productionOrder(product, vProhrom);
        ProductionOrder legacyOrder = productionOrder(product, null);
        SampleOrder paSamples = sampleOrder(product, vPa);
        SampleOrder legacySamples = sampleOrder(product, null);

        List<ProductProductionOrderRow> allRows = productService.getProductProductionOrders(
                product.getId(), null, null, null, null);
        assertThat(allRows).extracting(ProductProductionOrderRow::orderId)
                .containsExactlyInAnyOrder(paOrder.getId(), prohromOrder.getId(), legacyOrder.getId());
        assertThat(allRows).filteredOn(row -> row.orderId().equals(paOrder.getId()))
                .singleElement()
                .satisfies(row -> assertThat(row.productVariantId()).isEqualTo(vPa));
        assertThat(allRows).filteredOn(row -> row.orderId().equals(legacyOrder.getId()))
                .singleElement()
                .satisfies(row -> assertThat(row.productVariantId()).isNull());

        List<ProductProductionOrderRow> paRows = productService.getProductProductionOrders(
                product.getId(), null, null, null, vPa);
        assertThat(paRows).extracting(ProductProductionOrderRow::orderId)
                .containsExactly(paOrder.getId());

        List<ProductSampleOrderRow> allSamples = productService.getProductSampleOrders(
                product.getId(), null, null, null, null);
        assertThat(allSamples).extracting(ProductSampleOrderRow::orderId)
                .containsExactlyInAnyOrder(paSamples.getId(), legacySamples.getId());

        List<ProductSampleOrderRow> paSampleRows = productService.getProductSampleOrders(
                product.getId(), null, null, null, vPa);
        assertThat(paSampleRows).extracting(ProductSampleOrderRow::orderId)
                .containsExactly(paSamples.getId());
        assertThat(paSampleRows).singleElement()
                .satisfies(row -> assertThat(row.productVariantId()).isEqualTo(vPa));
    }
}
