package com.aleksandarparipovic.marel_app;

import com.aleksandarparipovic.marel_app.common.ConflictException;
import com.aleksandarparipovic.marel_app.manufacturing_time_request.ManufacturingTimeRequestService;
import com.aleksandarparipovic.marel_app.manufacturing_time_request.ManufacturingTimeRequestType;
import com.aleksandarparipovic.marel_app.manufacturing_time_request.dto.ManufacturingTimeRequestCreateRequest;
import com.aleksandarparipovic.marel_app.manufacturing_time_request.dto.ManufacturingTimeRequestResponse;
import com.aleksandarparipovic.marel_app.operation.Operation;
import com.aleksandarparipovic.marel_app.operation.OperationService;
import com.aleksandarparipovic.marel_app.operation.dto.OperationCreateRequest;
import com.aleksandarparipovic.marel_app.operation.dto.OperationDto;
import com.aleksandarparipovic.marel_app.operation.repository.OperationRepository;
import com.aleksandarparipovic.marel_app.product.Product;
import com.aleksandarparipovic.marel_app.product.repository.ProductRepository;
import com.aleksandarparipovic.marel_app.product_family.ProductFamily;
import com.aleksandarparipovic.marel_app.product_family.ProductFamilyRepository;
import com.aleksandarparipovic.marel_app.product_manufacturing_time.ProductManufacturingTime;
import com.aleksandarparipovic.marel_app.product_manufacturing_time.ProductManufacturingTimeService;
import com.aleksandarparipovic.marel_app.product_manufacturing_time.dto.ProductManufacturingTimeCreateRequest;
import com.aleksandarparipovic.marel_app.product_type.ProductType;
import com.aleksandarparipovic.marel_app.product_type.ProductTypeRepository;
import com.aleksandarparipovic.marel_app.product_variant.ProductVariant;
import com.aleksandarparipovic.marel_app.product_variant.ProductVariantService;
import com.aleksandarparipovic.marel_app.production_order.ProductionOrder;
import com.aleksandarparipovic.marel_app.production_order.ProductionOrderStatus;
import com.aleksandarparipovic.marel_app.production_order.repository.ProductionOrderRepository;
import com.aleksandarparipovic.marel_app.production_order_line_item.ProductionOrderLineItem;
import com.aleksandarparipovic.marel_app.production_order_line_item.repository.ProductionOrderLineItemRepository;
import com.aleksandarparipovic.marel_app.role.Role;
import com.aleksandarparipovic.marel_app.role.RoleRepository;
import com.aleksandarparipovic.marel_app.support.AbstractIntegrationTest;
import com.aleksandarparipovic.marel_app.support.PayrollScenarioFixture;
import com.aleksandarparipovic.marel_app.user.User;
import com.aleksandarparipovic.marel_app.user.UserAccountStatus;
import com.aleksandarparipovic.marel_app.user.UserRepository;
import com.aleksandarparipovic.marel_app.variant_attribute.VariantAttribute;
import com.aleksandarparipovic.marel_app.variant_attribute.VariantAttributeOption;
import com.aleksandarparipovic.marel_app.variant_attribute.VariantAttributeOptionRepository;
import com.aleksandarparipovic.marel_app.variant_attribute.VariantAttributeRepository;
import com.aleksandarparipovic.marel_app.work_code.WorkCodeCategory;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Vreme izrade po varijanti (vlasnik 2026-12-09, V96):
 * the calculator lists every live operation in step order and narrows it by
 * chosen attribute values; a request remembers its variant (the line's, or
 * the picked values found-or-made); a saved time made from values names the
 * same variant.
 */
@Transactional
class ManufacturingTimeVariantIT extends AbstractIntegrationTest {

    @Autowired private OperationService operationService;
    @Autowired private OperationRepository operationRepository;
    @Autowired private ProductRepository productRepository;
    @Autowired private ProductTypeRepository typeRepository;
    @Autowired private ProductFamilyRepository familyRepository;
    @Autowired private VariantAttributeRepository attributeRepository;
    @Autowired private VariantAttributeOptionRepository optionRepository;
    @Autowired private ProductVariantService variantService;
    @Autowired private ManufacturingTimeRequestService requestService;
    @Autowired private ProductManufacturingTimeService timeService;
    @Autowired private ProductionOrderRepository orderRepository;
    @Autowired private ProductionOrderLineItemRepository lineItemRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private RoleRepository roleRepository;
    @Autowired private PayrollScenarioFixture fixture;
    @Autowired private EntityManager entityManager;

    private Product product;
    private WorkCodeCategory category;
    private VariantAttributeOption geomet;
    private VariantAttributeOption prohrom;
    private VariantAttributeOption pa;

    @BeforeEach
    void setUp() {
        category = fixture.scenario().build().workCategory();
        ProductFamily family = familyRepository.saveAndFlush(
                ProductFamily.builder().name("IT-Fam-mtv-" + System.nanoTime()).build());
        ProductType type = typeRepository.saveAndFlush(ProductType.builder()
                .family(family).name("IT-Tip-mtv").code("ITMTV").build());
        VariantAttribute sraf = attributeRepository.saveAndFlush(VariantAttribute.builder()
                .productType(type).name("Šraf").build()); // required by default
        VariantAttribute navrtka = attributeRepository.saveAndFlush(VariantAttribute.builder()
                .productType(type).name("Navrtka").required(false).build());
        geomet = optionRepository.saveAndFlush(VariantAttributeOption.builder()
                .attribute(sraf).value("Geomet").build());
        prohrom = optionRepository.saveAndFlush(VariantAttributeOption.builder()
                .attribute(sraf).value("Prohrom").build());
        pa = optionRepository.saveAndFlush(VariantAttributeOption.builder()
                .attribute(navrtka).value("PA").build());
        Product p = fixture.product("IT-Proizvod-mtv");
        p.setProductType(type);
        product = productRepository.saveAndFlush(p);
    }

    private Operation op(String name, Integer step, Long... optionIds) {
        OperationCreateRequest request = new OperationCreateRequest();
        request.setProductId(product.getId());
        request.setOperationName(name);
        request.setWorkCodeCategoryId(category.getId());
        request.setNormRequired(false);
        request.setSortOrder(step);
        request.setVariantAttributeOptionIds(List.of(optionIds));
        Long id = operationService.create(request).getOperationId();
        entityManager.flush();
        return operationRepository.findById(id).orElseThrow();
    }

    private List<Long> calculator(List<Long> optionIds) {
        return operationService
                .getAllOperationsForProductDto(product.getId(), LocalDate.now(), null, null, optionIds, true)
                .stream().map(OperationDto::getId).toList();
    }

    private User user() {
        Role role = roleRepository.findAll().stream().findFirst().orElseThrow();
        long n = System.nanoTime();
        return userRepository.save(User.builder()
                .username("mtv-" + n).passwordHash("x").firstName("Test").lastName("Mtv")
                .emailAddress("mtv-" + n + "@example.rs").role(role)
                .accountStatus(UserAccountStatus.ACTIVE).active(true).build());
    }

    private ManufacturingTimeRequestCreateRequest ask() {
        ManufacturingTimeRequestCreateRequest request = new ManufacturingTimeRequestCreateRequest();
        request.setProductId(product.getId());
        request.setRequestType(ManufacturingTimeRequestType.CREATE);
        request.setDescription("Vreme po varijanti");
        return request;
    }

    @Test
    @DisplayName("with nothing chosen the calculator lists EVERY live operation, in step order")
    void everyOperationInStepOrder() {
        Operation unplaced = op("Pakovanje", null);
        Operation third = op("Livenje PAL", 3, geomet.getId());
        Operation first = op("Sečenje", 1);
        Operation second = op("Štancovanje", 2, prohrom.getId());

        // No live variant carries Geomet or Prohrom — still offered here.
        assertThat(calculator(null))
                .containsExactly(first.getId(), second.getId(), third.getId(), unplaced.getId());
    }

    @Test
    @DisplayName("chosen values narrow by compatibility: an open attribute keeps its bound operations")
    void valuesNarrowByCompatibility() {
        Operation plain = op("Sečenje", 1);
        Operation geo = op("Livenje GEO", 2, geomet.getId());
        Operation pro = op("Livenje PRO", 2, prohrom.getId());
        Operation withPa = op("Montaža PA", 3, pa.getId());

        assertThat(calculator(List.of(geomet.getId())))
                .containsExactly(plain.getId(), geo.getId(), withPa.getId())
                .doesNotContain(pro.getId());
        assertThat(calculator(List.of(prohrom.getId(), pa.getId())))
                .containsExactly(plain.getId(), pro.getId(), withPa.getId());
    }

    @Test
    @DisplayName("a standalone request remembers the picked values — the same combination twice is one variant")
    void standaloneRequestRemembersValues() {
        User requester = user();
        ManufacturingTimeRequestCreateRequest first = ask();
        first.setVariantOptionIds(List.of(geomet.getId(), pa.getId()));
        ManufacturingTimeRequestResponse one = requestService.create(first, requester.getId());

        ManufacturingTimeRequestCreateRequest second = ask();
        second.setVariantOptionIds(List.of(pa.getId(), geomet.getId()));
        ManufacturingTimeRequestResponse two = requestService.create(second, requester.getId());

        assertThat(one.productVariantId()).isNotNull().isEqualTo(two.productVariantId());
        assertThat(one.productVariantOptionIds()).containsExactlyInAnyOrder(geomet.getId(), pa.getId());
        assertThat(one.productVariantLabel()).contains("Geomet").contains("PA");

        ManufacturingTimeRequestResponse whole = requestService.create(ask(), requester.getId());
        assertThat(whole.productVariantId()).isNull();
        assertThat(whole.productVariantOptionIds()).isEmpty();
    }

    @Test
    @DisplayName("a request missing a required value is refused by name")
    void requiredValueMissingIsRefused() {
        User requester = user();
        ManufacturingTimeRequestCreateRequest request = ask();
        request.setVariantOptionIds(List.of(pa.getId()));

        assertThatThrownBy(() -> requestService.create(request, requester.getId()))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("Šraf");
    }

    @Test
    @DisplayName("a request raised on an order line takes the line's variant, whatever was sent")
    void lineRequestTakesTheLinesVariant() {
        ProductVariant variant = variantService.findOrCreateEntity(product, List.of(prohrom.getId()));
        ProductionOrder order = orderRepository.save(ProductionOrder.builder()
                .code("PN-MTV-" + System.nanoTime()).name("Nalog MTV")
                .status(ProductionOrderStatus.CREATED).testingRequired(false)
                .isHighPriority(false).isAnnounced(false).hasSuccessiveDeliveries(false)
                .isActive(true).build());
        ProductionOrderLineItem line = new ProductionOrderLineItem();
        line.setProductionOrder(order);
        line.setProduct(product);
        line.setProductVariant(variant);
        line.setQuantity(10);
        line.setProductDescription("Stavka MTV");
        line.setLineOrder(1);
        line.setIsActive(true);
        line = lineItemRepository.save(line);

        ManufacturingTimeRequestCreateRequest request = ask();
        request.setProductionOrderLineItemId(line.getId());
        request.setVariantOptionIds(List.of(geomet.getId()));
        ManufacturingTimeRequestResponse response = requestService.create(request, user().getId());

        assertThat(response.productVariantId()).isEqualTo(variant.getId());
        assertThat(response.productVariantOptionIds()).containsExactly(prohrom.getId());
    }

    @Test
    @DisplayName("a time saved from values names the variant those values make")
    void timeSavedFromValues() {
        ManufacturingTimeRequestCreateRequest ask = ask();
        ask.setVariantOptionIds(List.of(geomet.getId()));
        Long asked = requestService.create(ask, user().getId()).productVariantId();

        ProductManufacturingTimeCreateRequest req = new ProductManufacturingTimeCreateRequest();
        req.setProductId(product.getId());
        req.setTitle("Geomet");
        req.setProductName(product.getProductName());
        req.setManufacturingCoefficient(BigDecimal.ONE);
        req.setProductsPerHour(BigDecimal.TEN);
        req.setManufacturingTimeSeconds(360);
        req.setVariantOptionIds(List.of(geomet.getId()));
        ProductManufacturingTime saved = timeService.createForUser(req, user());

        assertThat(saved.getProductVariant()).isNotNull();
        assertThat(saved.getProductVariant().getId()).isEqualTo(asked);
    }
}
