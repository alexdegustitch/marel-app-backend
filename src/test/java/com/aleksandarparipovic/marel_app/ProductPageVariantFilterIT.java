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
import com.aleksandarparipovic.marel_app.product_variant.ProductVariantRepository;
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
 * The product page narrowed by CHOSEN ATTRIBUTE VALUES (not a concrete
 * variant — the owner's correction, 2026-12-08): operations keep everything
 * COMPATIBLE with the choice (a binding on an attribute left open does not
 * exclude), while the order tables keep the lines whose variant carries EVERY
 * chosen value. Unfiltered, the page stays the product's full registry.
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
    @Autowired private ProductVariantRepository variantRepository;

    private VariantAttributeOption pa;
    private VariantAttributeOption prohrom;
    private VariantAttributeOption geomet;
    private VariantAttributeOption obican;

    private Product typedProduct() {
        ProductFamily family = familyRepository.saveAndFlush(
                ProductFamily.builder().name("IT-Fam-pagefilter-" + System.nanoTime()).build());
        ProductType type = typeRepository.saveAndFlush(ProductType.builder()
                .family(family)
                .name("IT-Tip-pagefilter-" + System.nanoTime())
                .code("ITPF" + COUNTER.incrementAndGet())
                .build());
        VariantAttribute navrtka = attributeRepository.saveAndFlush(VariantAttribute.builder()
                .productType(type).name("Navrtka").required(true).build());
        VariantAttribute sraf = attributeRepository.saveAndFlush(VariantAttribute.builder()
                .productType(type).name("Šraf").required(false).build());
        pa = optionRepository.saveAndFlush(VariantAttributeOption.builder()
                .attribute(navrtka).value("PA").build());
        prohrom = optionRepository.saveAndFlush(VariantAttributeOption.builder()
                .attribute(navrtka).value("Prohrom").build());
        geomet = optionRepository.saveAndFlush(VariantAttributeOption.builder()
                .attribute(sraf).value("Geomet").build());
        obican = optionRepository.saveAndFlush(VariantAttributeOption.builder()
                .attribute(sraf).value("Običan").build());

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
    @DisplayName("operations keep what is COMPATIBLE: a binding on an open attribute stays in")
    void operationsFollowChosenValues() {
        PayrollScenarioFixture.Scenario scenario = fixture.scenario().build();
        Product product = typedProduct();
        Operation livenje = fixture.operation(product, scenario.workCategory(), 40);
        Operation opPa = fixture.operation(product, scenario.workCategory(), 50);
        Operation opProhrom = fixture.operation(product, scenario.workCategory(), 60);
        Operation opPaGeomet = fixture.operation(product, scenario.workCategory(), 70);
        operationService.setBinding(opPa.getId(), List.of(pa.getId()));
        operationService.setBinding(opProhrom.getId(), List.of(prohrom.getId()));
        operationService.setBinding(opPaGeomet.getId(), List.of(pa.getId(), geomet.getId()));

        List<OperationDto> all = productService.getProductOperations(
                product.getId(), null, null, null, null);
        assertThat(all).hasSize(4);

        // Only Navrtka chosen: the Šraf stays open, so the PA+Geomet operation stays in.
        List<OperationDto> paOnly = productService.getProductOperations(
                product.getId(), null, null, null, List.of(pa.getId()));
        assertThat(paOnly).extracting(OperationDto::getId)
                .containsExactlyInAnyOrder(livenje.getId(), opPa.getId(), opPaGeomet.getId());

        // Šraf chosen too — a contradicting binding now drops out.
        List<OperationDto> paObican = productService.getProductOperations(
                product.getId(), null, null, null, List.of(pa.getId(), obican.getId()));
        assertThat(paObican).extracting(OperationDto::getId)
                .containsExactlyInAnyOrder(livenje.getId(), opPa.getId());
    }

    @Test
    @DisplayName("search matches the name as shown — value codes in brackets included")
    void searchMatchesShownNameWithValueCodes() {
        PayrollScenarioFixture.Scenario scenario = fixture.scenario().build();
        Product product = typedProduct();
        Operation livenje = fixture.operation(product, scenario.workCategory(), 40);
        Operation opPa = fixture.operation(product, scenario.workCategory(), 50);
        Operation opPaGeomet = fixture.operation(product, scenario.workCategory(), 70);
        operationService.setBinding(opPa.getId(), List.of(pa.getId()));
        operationService.setBinding(opPaGeomet.getId(), List.of(pa.getId(), geomet.getId()));

        // A code alone finds every operation carrying it.
        assertThat(productService.getProductOperations(product.getId(), "geomet", null, null, null))
                .extracting(OperationDto::getId)
                .containsExactly(opPaGeomet.getId());

        // The full shown name — stored name + bracketed codes — finds that one operation.
        String shown = productService.getProductOperations(product.getId(), null, null, null, null)
                .stream().filter(o -> o.getId().equals(opPa.getId()))
                .findFirst().orElseThrow().getOperationName();
        assertThat(shown).endsWith("(PA)");
        assertThat(productService.getProductOperations(
                        product.getId(), shown.toUpperCase(), null, null, null))
                .extracting(OperationDto::getId)
                .containsExactly(opPa.getId());

        // The stored name still matches on its own.
        assertThat(productService.getProductOperations(
                        product.getId(), livenje.getOpName(), null, null, null))
                .extracting(OperationDto::getId)
                .contains(livenje.getId());
    }

    @Test
    @DisplayName("two values of one attribute, or another type's value, answer 400")
    void choiceIsValidated() {
        Product product = typedProduct();
        // typedProduct() overwrites the option fields — pin THIS type's ids first.
        Long paId = pa.getId();
        Long prohromId = prohrom.getId();
        Product other = typedProduct(); // a second type, foreign to the first product's

        assertThatThrownBy(() -> productService.getProductOperations(
                product.getId(), null, null, null, List.of(paId, prohromId)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("jedna vrednost");

        assertThatThrownBy(() -> productService.getProductProductionOrders(
                other.getId(), null, null, null, List.of(paId)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("ne pripada");
    }

    @Test
    @DisplayName("order tables keep the lines whose variant carries EVERY chosen value")
    void orderRowsFollowChosenValues() {
        Product product = typedProduct();
        Long vPaGeomet = variantOf(product, pa.getId(), geomet.getId());
        Long vProhrom = variantOf(product, prohrom.getId());

        ProductionOrder paOrder = productionOrder(product, vPaGeomet);
        ProductionOrder prohromOrder = productionOrder(product, vProhrom);
        ProductionOrder legacyOrder = productionOrder(product, null);
        SampleOrder paSamples = sampleOrder(product, vPaGeomet);
        SampleOrder legacySamples = sampleOrder(product, null);

        List<ProductProductionOrderRow> allRows = productService.getProductProductionOrders(
                product.getId(), null, null, null, null);
        assertThat(allRows).extracting(ProductProductionOrderRow::orderId)
                .containsExactlyInAnyOrder(paOrder.getId(), prohromOrder.getId(), legacyOrder.getId());
        assertThat(allRows).filteredOn(row -> row.orderId().equals(legacyOrder.getId()))
                .singleElement()
                .satisfies(row -> assertThat(row.productVariantId()).isNull());

        // Navrtka=PA alone already narrows to the PA·Geomet variant's lines.
        List<ProductProductionOrderRow> paRows = productService.getProductProductionOrders(
                product.getId(), null, null, null, List.of(pa.getId()));
        assertThat(paRows).extracting(ProductProductionOrderRow::orderId)
                .containsExactly(paOrder.getId());
        assertThat(paRows.get(0).productVariantId()).isEqualTo(vPaGeomet);

        // A combination no variant carries: an empty page, not an error.
        assertThat(productService.getProductProductionOrders(
                product.getId(), null, null, null, List.of(pa.getId(), obican.getId())))
                .isEmpty();

        List<ProductSampleOrderRow> paSampleRows = productService.getProductSampleOrders(
                product.getId(), null, null, null, List.of(pa.getId(), geomet.getId()));
        assertThat(paSampleRows).extracting(ProductSampleOrderRow::orderId)
                .containsExactly(paSamples.getId());
        assertThat(productService.getProductSampleOrders(
                product.getId(), null, null, null, null))
                .extracting(ProductSampleOrderRow::orderId)
                .containsExactlyInAnyOrder(paSamples.getId(), legacySamples.getId());
    }
}
