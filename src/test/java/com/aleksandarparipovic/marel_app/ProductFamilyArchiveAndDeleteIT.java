package com.aleksandarparipovic.marel_app;

import com.aleksandarparipovic.marel_app.auth.PasswordConfirmationService;
import com.aleksandarparipovic.marel_app.common.ConflictException;
import com.aleksandarparipovic.marel_app.product.Product;
import com.aleksandarparipovic.marel_app.product.ProductService;
import com.aleksandarparipovic.marel_app.product.repository.ProductRepository;
import com.aleksandarparipovic.marel_app.product_family.ProductFamily;
import com.aleksandarparipovic.marel_app.product_family.ProductFamilyDeletionService;
import com.aleksandarparipovic.marel_app.product_family.ProductFamilyRepository;
import com.aleksandarparipovic.marel_app.product_family.ProductFamilyService;
import com.aleksandarparipovic.marel_app.product_family.dto.ProductFamilyArchivePreview;
import com.aleksandarparipovic.marel_app.product_type.ProductType;
import com.aleksandarparipovic.marel_app.product_type.ProductTypeRepository;
import com.aleksandarparipovic.marel_app.product_type.ProductTypeService;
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
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The type rules, one level up: a family archives with its types and their
 * products (never past an open order) and restores exactly those; it is
 * deleted with them only on consent and only when nothing of it was used.
 */
@Transactional
class ProductFamilyArchiveAndDeleteIT extends AbstractIntegrationTest {

    @Autowired private ProductFamilyService familyService;
    @Autowired private ProductFamilyDeletionService deletionService;
    @Autowired private ProductFamilyRepository familyRepository;
    @Autowired private ProductTypeService typeService;
    @Autowired private ProductTypeRepository typeRepository;
    @Autowired private ProductService productService;
    @Autowired private ProductRepository productRepository;
    @Autowired private PayrollScenarioFixture fixture;
    @Autowired private EntityManager em;
    /** The signature has tests of its own; here every password is right. */
    @MockitoBean private PasswordConfirmationService passwordConfirmation;

    private ProductFamily family;

    @BeforeEach
    void aFamily() {
        family = ProductFamily.builder().name("IT-Porodica-" + System.nanoTime()).build();
        em.persist(family);
        em.flush();
    }

    private ProductType type() {
        ProductType type = ProductType.builder()
                .family(family).name("IT-Tip-" + System.nanoTime()).code("T" + System.nanoTime()).build();
        em.persist(type);
        em.flush();
        return type;
    }

    private Product product(ProductType type) {
        Product product = fixture.product("IT-P-" + System.nanoTime());
        product.setProductType(type);
        em.flush();
        return product;
    }

    /** Filed directly in the family, in no type (V113). */
    private Product directProduct() {
        Product product = fixture.product("IT-D-" + System.nanoTime());
        product.setFamily(family);
        em.flush();
        return product;
    }

    private void onOrder(Product product, ProductionOrderStatus status) {
        ProductionOrder order = ProductionOrder.builder()
                .code("POR-" + System.nanoTime()).name("Nalog").status(status)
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
    }

    private boolean typeActive(Long id) {
        em.flush();
        em.clear();
        return typeRepository.findById(id).orElseThrow().getIsActive();
    }

    private boolean productArchived(Long id) {
        em.flush();
        em.clear();
        return productRepository.findById(id).orElseThrow().isArchived();
    }

    private boolean familyExists() {
        return ((Number) em.createNativeQuery("SELECT count(*) FROM product_families WHERE id = :id")
                .setParameter("id", family.getId()).getSingleResult()).longValue() == 1;
    }

    @Test
    @DisplayName("archiving takes types and products along; restoring wakes exactly those")
    void archiveAndRestoreTravelTogether() {
        ProductType first = type();
        ProductType second = type();
        Long a = product(first).getId();
        Long b = product(second).getId();
        ProductType shelved = type();
        typeService.deactivate(shelved.getId(), "x", null);

        assertThat(familyService.archivePreview(family.getId()))
                .isEqualTo(new ProductFamilyArchivePreview(List.of(), 2, 2));

        familyService.deactivate(family.getId(), "x", null);
        assertThat(typeActive(first.getId())).isFalse();
        assertThat(typeActive(second.getId())).isFalse();
        assertThat(productArchived(a)).isTrue();
        assertThat(productArchived(b)).isTrue();

        familyService.restore(family.getId());
        assertThat(typeActive(first.getId())).isTrue();
        assertThat(typeActive(second.getId())).isTrue();
        assertThat(productArchived(a)).isFalse();
        assertThat(productArchived(b)).isFalse();
        // Archived on its own before: stays archived.
        assertThat(typeActive(shelved.getId())).isFalse();
    }

    @Test
    @DisplayName("products directly in the family travel with it; one archived on its own stays")
    void directProductsTravelToo() {
        Long direct = directProduct().getId();
        Long inType = product(type()).getId();
        Product shelved = directProduct();
        productService.archiveProduct(shelved.getId(), "x", null);

        assertThat(familyService.archivePreview(family.getId()))
                .isEqualTo(new ProductFamilyArchivePreview(List.of(), 1, 2));
        familyService.deactivate(family.getId(), "x", null);
        assertThat(productArchived(direct)).isTrue();
        assertThat(productArchived(inType)).isTrue();

        familyService.restore(family.getId());
        assertThat(productArchived(direct)).isFalse();
        assertThat(productArchived(inType)).isFalse();
        assertThat(productArchived(shelved.getId())).isTrue();
    }

    @Test
    @DisplayName("a direct product on an open order keeps the family; an unused one is deleted with it on consent")
    void directProductsGuardTheFamily() {
        Product direct = directProduct();
        assertThat(deletionService.preview(family.getId()).products()).isEqualTo(1);
        assertThatThrownBy(() -> deletionService.delete(family.getId(), false))
                .isInstanceOf(ConflictException.class).hasMessageContaining("Potvrdite");

        onOrder(direct, ProductionOrderStatus.CREATED);
        assertThatThrownBy(() -> familyService.deactivate(family.getId(), "x", null))
                .isInstanceOf(ConflictException.class).hasMessageContaining(direct.getProductName());
        assertThatThrownBy(() -> deletionService.delete(family.getId(), true))
                .isInstanceOf(ConflictException.class);
        assertThat(familyExists()).isTrue();
    }

    @Test
    @DisplayName("a family with only direct products is deleted with them, on consent")
    void deletesDirectProducts() {
        Long direct = directProduct().getId();
        deletionService.delete(family.getId(), true);
        em.clear();
        assertThat(familyExists()).isFalse();
        assertThat(productRepository.existsById(direct)).isFalse();
    }

    @Test
    @DisplayName("one product on an open order keeps the whole family live")
    void openOrderBlocksArchive() {
        ProductType type = type();
        Product ordered = product(type);
        onOrder(ordered, ProductionOrderStatus.CREATED);

        assertThat(familyService.archivePreview(family.getId()).blockers())
                .singleElement().asString().contains(ordered.getProductName());
        assertThatThrownBy(() -> familyService.deactivate(family.getId(), "x", null))
                .isInstanceOf(ConflictException.class);
        assertThat(typeActive(type.getId())).isTrue();
        assertThat(familyRepository.findById(family.getId()).orElseThrow().getIsActive()).isTrue();
    }

    @Test
    @DisplayName("an empty family goes at once; one with types only on consent, with all of them")
    void deleteNeedsConsent() {
        ProductFamily empty = ProductFamily.builder().name("IT-Prazna-" + System.nanoTime()).build();
        em.persist(empty);
        em.flush();
        deletionService.delete(empty.getId(), false);
        assertThat(familyRepository.existsById(empty.getId())).isFalse();

        ProductType type = type();
        Long productId = product(type).getId();
        assertThat(deletionService.preview(family.getId()).types()).isEqualTo(1);
        assertThatThrownBy(() -> deletionService.delete(family.getId(), false))
                .isInstanceOf(ConflictException.class).hasMessageContaining("Potvrdite");

        deletionService.delete(family.getId(), true);
        em.clear();
        assertThat(familyExists()).isFalse();
        assertThat(typeRepository.existsById(type.getId())).isFalse();
        assertThat(productRepository.existsById(productId)).isFalse();
    }

    @Test
    @DisplayName("one used product — even long delivered — keeps the family")
    void usedProductBlocksDelete() {
        ProductType type = type();
        Product used = product(type);
        onOrder(used, ProductionOrderStatus.DELIVERED);

        assertThat(deletionService.preview(family.getId()).blockers())
                .singleElement().asString().startsWith("Tip " + type.getName()).contains(used.getProductName());
        assertThatThrownBy(() -> deletionService.delete(family.getId(), true))
                .isInstanceOf(ConflictException.class);
        assertThat(familyExists()).isTrue();
    }
}
