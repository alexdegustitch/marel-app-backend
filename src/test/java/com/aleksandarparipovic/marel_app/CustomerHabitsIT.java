package com.aleksandarparipovic.marel_app;

import com.aleksandarparipovic.marel_app.common.ConflictException;
import com.aleksandarparipovic.marel_app.customer.CustomerService;
import com.aleksandarparipovic.marel_app.customer.dto.CustomerCreateRequest;
import com.aleksandarparipovic.marel_app.customer_frequent_variant.CustomerFrequentVariantService;
import com.aleksandarparipovic.marel_app.customer_frequent_variant.dto.CustomerFrequentVariantDtos.CreateRequest;
import com.aleksandarparipovic.marel_app.customer_frequent_variant.dto.CustomerFrequentVariantDtos.Row;
import com.aleksandarparipovic.marel_app.customer_frequent_variant.dto.CustomerFrequentVariantDtos.UpdateRequest;
import com.aleksandarparipovic.marel_app.product.Product;
import com.aleksandarparipovic.marel_app.support.AbstractIntegrationTest;
import com.aleksandarparipovic.marel_app.support.PayrollScenarioFixture;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * A customer's habits (V104 + V105): what the order form fills in by itself
 * when a product is picked for this customer.
 *
 * <p>What must stay true: exactly one row per product is primary while the
 * product has any; a habit may be a note without a variant, but never neither;
 * a note-only habit exists at most once per product.
 */
@Transactional
class CustomerHabitsIT extends AbstractIntegrationTest {

    private static final AtomicInteger COUNTER = new AtomicInteger();

    @Autowired private CustomerFrequentVariantService service;
    @Autowired private CustomerService customerService;
    @Autowired private PayrollScenarioFixture fixture;
    @Autowired private EntityManager entityManager;

    private Long customer() {
        CustomerCreateRequest request = new CustomerCreateRequest();
        request.setName("Kupac navike " + COUNTER.incrementAndGet());
        return customerService.create(request).getId();
    }

    private Long variantOf(Long productId) {
        return ((Number) entityManager.createNativeQuery(
                        "INSERT INTO product_variants (product_id, signature) VALUES (:p, :s) RETURNING id")
                .setParameter("p", productId)
                .setParameter("s", "it-habit-" + COUNTER.incrementAndGet())
                .getSingleResult()).longValue();
    }

    private Row byId(Long customerId, Long id) {
        return service.list(customerId).stream().filter(r -> r.id().equals(id)).findFirst().orElseThrow();
    }

    @Test
    @DisplayName("the first habit of a product is primary; a later one is not unless asked")
    void firstHabitIsPrimary() {
        Long customer = customer();
        Product product = fixture.product("IT-NAV-" + COUNTER.incrementAndGet());
        Long v1 = variantOf(product.getId());
        Long v2 = variantOf(product.getId());

        Row first = service.create(customer, new CreateRequest(product.getId(), v1, "crvena traka", null));
        Row second = service.create(customer, new CreateRequest(product.getId(), v2, null, null));

        assertThat(first.primary()).isTrue();
        assertThat(second.primary()).isFalse();
    }

    @Test
    @DisplayName("making another row primary moves the mark — never two at once")
    void primaryMoves() {
        Long customer = customer();
        Product product = fixture.product("IT-NAV-" + COUNTER.incrementAndGet());
        Row first = service.create(customer, new CreateRequest(product.getId(), variantOf(product.getId()), null, null));
        Row second = service.create(customer, new CreateRequest(product.getId(), variantOf(product.getId()), null, null));

        service.makePrimary(customer, second.id());
        entityManager.flush();
        entityManager.clear();

        assertThat(byId(customer, first.id()).primary()).isFalse();
        assertThat(byId(customer, second.id()).primary()).isTrue();

        // Asking at creation time moves it as well.
        Row third = service.create(customer, new CreateRequest(product.getId(), variantOf(product.getId()), null, true));
        entityManager.flush();
        entityManager.clear();
        List<Row> rows = service.list(customer);
        assertThat(rows.stream().filter(Row::primary).map(Row::id)).containsExactly(third.id());
    }

    @Test
    @DisplayName("deleting the primary hands the mark to the oldest remaining row")
    void deletingPrimaryHandsItOn() {
        Long customer = customer();
        Product product = fixture.product("IT-NAV-" + COUNTER.incrementAndGet());
        Row first = service.create(customer, new CreateRequest(product.getId(), variantOf(product.getId()), null, null));
        Row second = service.create(customer, new CreateRequest(product.getId(), variantOf(product.getId()), null, null));

        service.delete(customer, first.id());
        entityManager.flush();
        entityManager.clear();

        assertThat(byId(customer, second.id()).primary()).isTrue();
    }

    @Test
    @DisplayName("a habit can be just a note, once per product, and never empty")
    void noteOnlyHabit() {
        Long customer = customer();
        Product product = fixture.product("IT-NAV-" + COUNTER.incrementAndGet());

        Row note = service.create(customer, new CreateRequest(product.getId(), null, "pakovati po 10", null));
        assertThat(note.productVariantId()).isNull();
        assertThat(note.primary()).isTrue();

        assertThatThrownBy(() -> service.create(customer, new CreateRequest(product.getId(), null, "drugo", null)))
                .isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> service.create(customer, new CreateRequest(product.getId(), null, "  ", null)))
                .isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> service.updateNote(customer, note.id(), new UpdateRequest("")))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    @DisplayName("primary is per product — two products each keep their own")
    void primaryIsPerProduct() {
        Long customer = customer();
        Product a = fixture.product("IT-NAV-" + COUNTER.incrementAndGet());
        Product b = fixture.product("IT-NAV-" + COUNTER.incrementAndGet());

        Row ra = service.create(customer, new CreateRequest(a.getId(), variantOf(a.getId()), null, null));
        Row rb = service.create(customer, new CreateRequest(b.getId(), variantOf(b.getId()), null, null));

        assertThat(ra.primary()).isTrue();
        assertThat(rb.primary()).isTrue();
    }
}
