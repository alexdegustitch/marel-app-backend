package com.aleksandarparipovic.marel_app;

import com.aleksandarparipovic.marel_app.auth.PasswordConfirmationService;
import com.aleksandarparipovic.marel_app.common.ConflictException;
import com.aleksandarparipovic.marel_app.operation.Operation;
import com.aleksandarparipovic.marel_app.product.Product;
import com.aleksandarparipovic.marel_app.product.ProductService;
import com.aleksandarparipovic.marel_app.product.repository.ProductRepository;
import com.aleksandarparipovic.marel_app.product_family.ProductFamily;
import com.aleksandarparipovic.marel_app.product_type.ProductType;
import com.aleksandarparipovic.marel_app.product_type.ProductTypeDeletionService;
import com.aleksandarparipovic.marel_app.product_type.ProductTypeRepository;
import com.aleksandarparipovic.marel_app.product_type.ProductTypeService;
import com.aleksandarparipovic.marel_app.product_type.dto.ProductTypeArchivePreview;
import com.aleksandarparipovic.marel_app.product_type.dto.ProductTypeDeletePreview;
import com.aleksandarparipovic.marel_app.production_order.ProductionOrder;
import com.aleksandarparipovic.marel_app.production_order.ProductionOrderStatus;
import com.aleksandarparipovic.marel_app.production_order_line_item.ProductionOrderLineItem;
import com.aleksandarparipovic.marel_app.support.AbstractIntegrationTest;
import com.aleksandarparipovic.marel_app.support.PayrollScenarioFixture;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * A type and its products share a fate now: archiving takes the products along
 * (never past an open order) and restoring wakes exactly those; deleting takes
 * them too, only on explicit consent and only when not one was ever used.
 */
@Transactional
class ProductTypeArchiveAndDeleteIT extends AbstractIntegrationTest {

    @Autowired private ProductTypeService typeService;
    @Autowired private ProductTypeDeletionService deletionService;
    @Autowired private ProductTypeRepository typeRepository;
    @Autowired private ProductRepository productRepository;
    @Autowired private ProductService productService;
    @Autowired private PayrollScenarioFixture fixture;
    @Autowired private EntityManager em;
    @Autowired private WebApplicationContext context;
    /** The signature has tests of its own; here every password is right. */
    @MockitoBean private PasswordConfirmationService passwordConfirmation;

    private ProductType type;

    @BeforeEach
    void aType() {
        ProductFamily family = ProductFamily.builder().name("IT-Fam-" + System.nanoTime()).build();
        em.persist(family);
        type = newType(family);
    }

    private ProductType newType(ProductFamily family) {
        ProductType created = ProductType.builder()
                .family(family).name("IT-Tip-" + System.nanoTime()).code("T" + System.nanoTime()).build();
        em.persist(created);
        em.flush();
        return created;
    }

    private Product product() {
        Product product = fixture.product("IT-P-" + System.nanoTime());
        product.setProductType(type);
        em.flush();
        return product;
    }

    private ProductionOrder order(Product product, ProductionOrderStatus status) {
        ProductionOrder order = ProductionOrder.builder()
                .code("TIP-" + System.nanoTime()).name("Nalog").status(status)
                .testingRequired(false).isHighPriority(false).isAnnounced(false)
                .hasSuccessiveDeliveries(false).isActive(true).build();
        em.persist(order);
        ProductionOrderLineItem item = new ProductionOrderLineItem();
        item.setProductionOrder(order);
        item.setProduct(product);
        item.setQuantity(1);
        item.setLineOrder(1);
        item.setIsActive(true);
        em.persist(item);
        em.flush();
        return order;
    }

    private boolean archived(Long productId) {
        em.flush();
        em.clear();
        return productRepository.findById(productId).orElseThrow().isArchived();
    }

    private boolean typeExists() {
        return ((Number) em.createNativeQuery("SELECT count(*) FROM product_types WHERE id = :id")
                .setParameter("id", type.getId()).getSingleResult()).longValue() == 1;
    }

    // ── Archive / restore ────────────────────────────────────────────────────

    @Test
    @DisplayName("archiving takes the live products along; restoring wakes those and no others")
    void archiveAndRestoreTravelTogether() {
        Long first = product().getId();
        Long second = product().getId();
        Long before = product().getId();
        productService.archiveProduct(before, "x", null);

        assertThat(typeService.archivePreview(type.getId()))
                .isEqualTo(new ProductTypeArchivePreview(java.util.List.of(), 2));

        typeService.deactivate(type.getId(), "x", null);
        assertThat(archived(first)).isTrue();
        assertThat(archived(second)).isTrue();

        // Brought back and put away again by hand: no longer the type's doing.
        productService.restoreProduct(second);
        productService.archiveProduct(second, "x", null);

        typeService.restore(type.getId());
        assertThat(archived(first)).isFalse();
        assertThat(archived(second)).isTrue();
        assertThat(archived(before)).isTrue();
    }

    @Test
    @DisplayName("one product on an open order keeps the type and all its products live")
    void openOrderBlocksArchive() {
        Product free = product();
        Product ordered = product();
        ProductionOrder open = order(ordered, ProductionOrderStatus.CREATED);

        assertThat(typeService.archivePreview(type.getId()).blockers())
                .singleElement().asString()
                .contains(ordered.getProductName()).contains(open.getCode());
        assertThatThrownBy(() -> typeService.deactivate(type.getId(), "x", null))
                .isInstanceOf(ConflictException.class);
        assertThat(archived(free.getId())).isFalse();
        assertThat(typeRepository.findById(type.getId()).orElseThrow().getIsActive()).isTrue();
    }

    @Test
    @DisplayName("a delivered order is history, not a reason to stay")
    void deliveredOrderDoesNotBlockArchive() {
        Long id = product().getId();
        order(productRepository.findById(id).orElseThrow(), ProductionOrderStatus.DELIVERED);

        typeService.deactivate(type.getId(), "x", null);
        assertThat(archived(id)).isTrue();
    }

    // ── Delete ───────────────────────────────────────────────────────────────

    @Test
    @DisplayName("an empty type goes, with its template, attributes and values")
    void emptyTypeIsDeleted() {
        sql("INSERT INTO product_type_attributes (product_type_id, name) VALUES (:t, 'Presek')");
        sql("INSERT INTO variant_attributes (product_type_id, name) VALUES (:t, 'Šraf')");
        sql("""
                INSERT INTO variant_attribute_options (variant_attribute_id, value)
                SELECT id, 'Prohrom' FROM variant_attributes WHERE product_type_id = :t""");
        sql("INSERT INTO product_type_operations (product_type_id, op_name) VALUES (:t, 'Prva')");
        sql("INSERT INTO product_type_operations (product_type_id, op_name) VALUES (:t, 'Druga')");
        sql("""
                INSERT INTO product_type_operation_dependencies (operation_id, required_operation_id, product_type_id)
                SELECT max(id), min(id), :t FROM product_type_operations WHERE product_type_id = :t""");
        sql("""
                INSERT INTO product_type_operation_binding_attributes
                    (product_type_operation_id, variant_attribute_id, product_type_id)
                SELECT (SELECT max(id) FROM product_type_operations WHERE product_type_id = :t),
                       (SELECT id FROM variant_attributes WHERE product_type_id = :t), :t""");

        ProductTypeDeletePreview preview = deletionService.preview(type.getId());
        assertThat(preview.deletable()).isTrue();
        assertThat(preview.products()).isZero();
        assertThat(preview.templateOperations()).isEqualTo(2);

        deletionService.delete(type.getId(), false);
        assertThat(typeExists()).isFalse();
    }

    @Test
    @DisplayName("unused products go only on explicit consent — archived ones included")
    void unusedProductsNeedConsent() {
        PayrollScenarioFixture.Scenario scenario = fixture.scenario().build();
        Product live = product();
        Operation operation = fixture.operation(live, scenario.workCategory(), 40);
        Product shelved = product();
        productService.archiveProduct(shelved.getId(), "x", null);
        Long liveId = live.getId();
        Long shelvedId = shelved.getId();
        Long operationId = operation.getId();
        em.flush();

        ProductTypeDeletePreview preview = deletionService.preview(type.getId());
        assertThat(preview.products()).isEqualTo(2);
        assertThat(preview.archivedProducts()).isEqualTo(1);

        assertThatThrownBy(() -> deletionService.delete(type.getId(), false))
                .isInstanceOf(ConflictException.class).hasMessageContaining("Potvrdite");
        assertThat(typeExists()).isTrue();

        deletionService.delete(type.getId(), true);
        em.clear();
        assertThat(typeExists()).isFalse();
        assertThat(productRepository.existsById(liveId)).isFalse();
        assertThat(productRepository.existsById(shelvedId)).isFalse();
        assertThat(((Number) em.createNativeQuery("SELECT count(*) FROM operations WHERE id = :id")
                .setParameter("id", operationId).getSingleResult()).longValue()).isZero();
    }

    @Test
    @DisplayName("one used product — even on a delivered order — keeps the type and the others")
    void usedProductBlocksDelete() {
        Product unused = product();
        Product used = product();
        order(used, ProductionOrderStatus.DELIVERED);

        ProductTypeDeletePreview preview = deletionService.preview(type.getId());
        assertThat(preview.deletable()).isFalse();
        assertThat(preview.blockers()).singleElement().asString().startsWith(used.getProductName());

        assertThatThrownBy(() -> deletionService.delete(type.getId(), true))
                .isInstanceOf(ConflictException.class);
        assertThat(typeExists()).isTrue();
        assertThat(productRepository.existsById(unused.getId())).isTrue();
    }

    @Test
    @DisplayName("a product moved to another type still holding this one's spec keeps it")
    void foreignSpecValueBlocksDelete() {
        Product moved = product();
        sql("INSERT INTO product_type_attributes (product_type_id, name) VALUES (:t, 'Presek')");
        em.createNativeQuery("""
                        INSERT INTO product_attribute_values (product_id, product_type_attribute_id, value)
                        SELECT :p, id, '95' FROM product_type_attributes WHERE product_type_id = :t""")
                .setParameter("p", moved.getId()).setParameter("t", type.getId()).executeUpdate();
        moved.setProductType(newType(type.getFamily()));
        em.flush();

        assertThat(deletionService.preview(type.getId()).blockers())
                .singleElement().asString().contains("drugih tipova");
    }

    // ── Who may ──────────────────────────────────────────────────────────────

    @Test
    @WithMockUser(roles = "commercial")
    @DisplayName("without the šifarnik permission neither restore nor delete is allowed")
    void commercialMayNotDecide() throws Exception {
        MockMvc mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        mvc.perform(delete("/api/product-types/" + type.getId())).andExpect(status().isForbidden());
        mvc.perform(put("/api/product-types/" + type.getId() + "/restore")).andExpect(status().isForbidden());
        assertThat(typeExists()).isTrue();
    }

    @Test
    @WithMockUser(roles = "supervisor")
    @DisplayName("with it, the delete goes through")
    void supervisorMayDelete() throws Exception {
        MockMvc mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        mvc.perform(delete("/api/product-types/" + type.getId() + "?withProducts=true"))
                .andExpect(status().isNoContent());
        assertThat(typeExists()).isFalse();
    }

    private void sql(String statement) {
        em.createNativeQuery(statement).setParameter("t", type.getId()).executeUpdate();
    }
}
