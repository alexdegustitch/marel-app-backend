package com.aleksandarparipovic.marel_app;

import com.aleksandarparipovic.marel_app.common.ConflictException;
import com.aleksandarparipovic.marel_app.operation.Operation;
import com.aleksandarparipovic.marel_app.operation.OperationService;
import com.aleksandarparipovic.marel_app.product.Product;
import com.aleksandarparipovic.marel_app.product.ProductDeletionService;
import com.aleksandarparipovic.marel_app.product_variant.ProductVariantService;
import com.aleksandarparipovic.marel_app.support.AbstractIntegrationTest;
import com.aleksandarparipovic.marel_app.support.PayrollScenarioFixture;
import com.aleksandarparipovic.marel_app.variant_attribute.VariantAttributeService;
import com.aleksandarparipovic.marel_app.variant_attribute.dto.VariantAttributeDtos.*;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityNotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** V114 — what a product varies by is its own: the names, the values and the way they go. */
@Transactional
class VariantAttributesBelongToTheProductIT extends AbstractIntegrationTest {

    @Autowired private VariantAttributeService service;
    @Autowired private ProductVariantService variantService;
    @Autowired private OperationService operationService;
    @Autowired private ProductDeletionService deletionService;
    @Autowired private PayrollScenarioFixture fixture;
    @Autowired private EntityManager em;

    private Product first;
    private Product second;

    @BeforeEach
    void twoProducts() {
        first = fixture.product("IT-Prvi-" + System.nanoTime());
        second = fixture.product("IT-Drugi-" + System.nanoTime());
    }

    private VariantAttributeDto attribute(Product product, String name) {
        VariantAttributeCreateRequest request = new VariantAttributeCreateRequest();
        request.setName(name);
        return service.create(product.getId(), request);
    }

    private Long value(VariantAttributeDto attribute, String value) {
        VariantAttributeOptionCreateRequest request = new VariantAttributeOptionCreateRequest();
        request.setValue(value);
        return service.createOption(attribute.getId(), request).getId();
    }

    @Test
    @DisplayName("a name is taken once per product, archived ones aside")
    void nameOncePerProduct() {
        VariantAttributeDto mine = attribute(first, "Šraf");
        assertThat(attribute(second, "Šraf").getProductId()).isEqualTo(second.getId());
        assertThatThrownBy(() -> attribute(first, "šraf")).isInstanceOf(ConflictException.class);

        service.archive(mine.getId());
        attribute(first, "ŠRAF");
        em.flush();
        assertThatThrownBy(() -> service.restore(mine.getId())).isInstanceOf(ConflictException.class);
        assertThat(service.listForProduct(first.getId())).hasSize(2);
        assertThat(service.listForProduct(second.getId())).hasSize(1);
    }

    @Test
    @DisplayName("another product's value enters neither a variant nor an operation")
    void anotherProductsValueIsRefused() {
        Long foreign = value(attribute(second, "Šraf"), "Prohrom");
        Operation operation = fixture.operation(first, fixture.scenario().build().workCategory(), 40);

        assertThatThrownBy(() -> variantService.findOrCreate(first.getId(), List.of(foreign)))
                .isInstanceOf(ConflictException.class).hasMessageContaining("ne pripada ovom proizvodu");
        assertThatThrownBy(() -> operationService.setBinding(operation.getId(), List.of(foreign)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("ne pripada ovom proizvodu");
    }

    @Test
    @DisplayName("what a retired type left behind unused is not found, and does not take a name")
    void leftoversAreInvisible() {
        long family = insert("INSERT INTO product_families (name) VALUES ('IT-F" + System.nanoTime() + "') RETURNING id");
        long type = insert("INSERT INTO product_types (family_id, name, code) VALUES (" + family + ", 'T', 'T') RETURNING id");
        long left = insert("INSERT INTO variant_attributes (product_type_id, name) VALUES (" + type + ", 'Vijak') RETURNING id");
        long kept = insert("INSERT INTO variant_attributes (product_id, product_type_id, name) VALUES ("
                + first.getId() + ", " + type + ", 'Šraf') RETURNING id");

        assertThatThrownBy(() -> service.archive(left)).isInstanceOf(EntityNotFoundException.class);
        assertThat(service.listFromRetiredType(type)).extracting(VariantAttributeDto::getId).containsExactly(kept);
        VariantAttributeUpdateRequest rename = new VariantAttributeUpdateRequest();
        rename.setName("Vijak");
        assertThat(service.update(kept, rename).getName()).isEqualTo("Vijak");
        em.flush();
    }

    @Test
    @DisplayName("a deleted product takes its attributes along, and the preview counts them")
    void goWithTheProduct() {
        VariantAttributeDto mine = attribute(first, "Šraf");
        variantService.findOrCreate(first.getId(), List.of(value(mine, "Prohrom")));
        attribute(second, "Šraf");
        em.flush();

        assertThat(deletionService.preview(first.getId()).variantAttributes()).isEqualTo(1);
        deletionService.delete(first.getId());
        em.clear();
        assertThatThrownBy(() -> service.listOptions(mine.getId())).isInstanceOf(EntityNotFoundException.class);
        assertThat(service.listForProduct(second.getId())).hasSize(1);
    }

    private long insert(String sql) {
        return ((Number) em.createNativeQuery(sql).getSingleResult()).longValue();
    }
}
