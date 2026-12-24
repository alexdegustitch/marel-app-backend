package com.aleksandarparipovic.marel_app;

import com.aleksandarparipovic.marel_app.common.ConflictException;
import com.aleksandarparipovic.marel_app.product.Product;
import com.aleksandarparipovic.marel_app.product.repository.ProductRepository;
import com.aleksandarparipovic.marel_app.product_substitute.ProductSubstituteService;
import com.aleksandarparipovic.marel_app.product_substitute.ProductToSubstituteService;
import com.aleksandarparipovic.marel_app.product_substitute.dto.ProductSubstituteDtos.ProductSubstituteCreateRequest;
import com.aleksandarparipovic.marel_app.product_substitute.dto.ProductSubstituteDtos.ProductSubstituteDto;
import com.aleksandarparipovic.marel_app.product_substitute.dto.ProductSubstituteDtos.ProductToSubstituteRequest;
import com.aleksandarparipovic.marel_app.support.AbstractIntegrationTest;
import com.aleksandarparipovic.marel_app.support.PayrollScenarioFixture;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * A row entered as a product, but really another product under a second
 * catalogue number, becomes that product's substitute: its number ends up
 * under the right product, and a row that was ever used stays exactly as it is.
 */
@Transactional
class ProductToSubstituteIT extends AbstractIntegrationTest {

    private static final AtomicInteger COUNTER = new AtomicInteger();

    @Autowired private ProductToSubstituteService service;
    @Autowired private ProductSubstituteService substituteService;
    @Autowired private ProductRepository productRepository;
    @Autowired private PayrollScenarioFixture fixture;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private EntityManager entityManager;

    @Test
    @DisplayName("the row goes, and its own catalogue number stands under the right product")
    void becomesASubstitute() {
        Product target = aProduct();
        Product mistake = aProduct();
        String number = "ZKAT-" + COUNTER.incrementAndGet();
        jdbc.update("UPDATE products SET catalog_number = ? WHERE id = ?", number, mistake.getId());
        fixture.operation(mistake, fixture.scenario().build().workCategory(), 40);
        reload();

        ProductSubstituteDto created = service.convert(mistake.getId(), request(target, "CT 95", number));
        reload();

        assertThat(productRepository.findById(mistake.getId())).isEmpty();
        assertThat(created.getProductId()).isEqualTo(target.getId());
        assertThat(substituteService.listForProduct(target.getId(), true)).singleElement().satisfies(s -> {
            assertThat(s.getName()).isEqualTo("Isto, drugi broj");
            assertThat(s.getCode()).isEqualTo("CT 95");
            assertThat(s.getCatalogNumber()).isEqualTo(number);
            assertThat(s.getValidFrom()).isEqualTo(LocalDate.now());
            assertThat(s.getNote()).isEqualTo("ranije poseban proizvod");
        });
    }

    @Test
    @DisplayName("substitutes it already had move along, archived ones stay archived")
    void itsOwnSubstitutesMove() {
        Product target = aProduct();
        Product mistake = aProduct();
        ProductSubstituteDto live = aSubstitute(mistake, "ZIV");
        ProductSubstituteDto archived = aSubstitute(mistake, "ARH");
        substituteService.archive(archived.getId());
        reload();

        service.convert(mistake.getId(), request(target, "NOVI", "ZKAT-" + COUNTER.incrementAndGet()));
        reload();

        assertThat(substituteService.listForProduct(target.getId(), false))
                .extracting(ProductSubstituteDto::getCode, ProductSubstituteDto::isArchived)
                .containsExactlyInAnyOrder(
                        org.assertj.core.groups.Tuple.tuple("NOVI", false),
                        org.assertj.core.groups.Tuple.tuple(live.getCode(), false),
                        org.assertj.core.groups.Tuple.tuple(archived.getCode(), true));
    }

    @Test
    @DisplayName("a substitute archived together with the row is not woken by restoring the target")
    void archivedWithTheRowStaysArchived() {
        Product target = aProduct();
        Product mistake = aProduct();
        aSubstitute(mistake, "SA");
        jdbc.update("UPDATE products SET is_active = false, archived_at = now() WHERE id = ?", mistake.getId());
        reload();

        service.convert(mistake.getId(), request(target, "NOVI", "ZKAT-" + COUNTER.incrementAndGet()));
        reload();
        jdbc.update("UPDATE products SET is_active = false, archived_at = now() WHERE id = ?", target.getId());
        jdbc.update("UPDATE products SET is_active = true, archived_at = null WHERE id = ?", target.getId());
        reload();

        assertThat(substituteService.listForProduct(target.getId(), true))
                .extracting(ProductSubstituteDto::getCode).containsExactly("NOVI");
    }

    @Test
    @DisplayName("a used product is refused with the reason, and nothing is touched")
    void usedProductStays() {
        Product target = aProduct();
        Product mistake = aProduct();
        aSubstitute(mistake, "ZIV");
        Long orderId = jdbc.queryForObject(
                "INSERT INTO production_orders (code, name, status) VALUES (?, 'IT nalog', 'CANCELLED') RETURNING id",
                Long.class, "IT-ZAM-" + COUNTER.incrementAndGet());
        jdbc.update("INSERT INTO production_order_line_items (production_order_id, product_id, quantity) VALUES (?, ?, 1)",
                orderId, mistake.getId());
        reload();

        assertThatThrownBy(() -> service.convert(mistake.getId(), request(target, "K", "ZKAT-" + COUNTER.incrementAndGet())))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("ne može da postane zamenski")
                .hasMessageContaining("proizvodnim nalozima");

        assertThat(productRepository.findById(mistake.getId())).isPresent();
        assertThat(substituteService.listForProduct(mistake.getId(), true)).hasSize(1);
        assertThat(substituteService.listForProduct(target.getId(), false)).isEmpty();
    }

    @Test
    @DisplayName("not of itself, not of an archived product, not with a code the target already uses")
    void impossibleTargets() {
        Product target = aProduct();
        Product mistake = aProduct();
        assertThatThrownBy(() -> service.convert(mistake.getId(), request(mistake, "K", "Z")))
                .isInstanceOf(IllegalArgumentException.class);

        ProductSubstituteDto theirs = aSubstitute(target, "ISTI");
        jdbc.update("INSERT INTO product_substitutes (product_id, name, code, catalog_number) VALUES (?, 'x', ?, ?)",
                mistake.getId(), theirs.getCode(), "ZKAT-" + COUNTER.incrementAndGet());
        reload();
        assertThatThrownBy(() -> service.convert(mistake.getId(), request(target, "K", "ZKAT-" + COUNTER.incrementAndGet())))
                .isInstanceOf(ConflictException.class).hasMessageContaining(theirs.getCode());

        jdbc.update("UPDATE products SET is_active = false, archived_at = now() WHERE id = ?", target.getId());
        reload();
        assertThatThrownBy(() -> service.convert(mistake.getId(), request(target, "K", "Z")))
                .isInstanceOf(ConflictException.class).hasMessageContaining("arhiviran");
    }

    private Product aProduct() {
        return fixture.product("IT-ZAM-P-" + COUNTER.incrementAndGet());
    }

    private ProductSubstituteDto aSubstitute(Product product, String code) {
        int n = COUNTER.incrementAndGet();
        ProductSubstituteCreateRequest request = new ProductSubstituteCreateRequest();
        request.setName("Zamenski " + n);
        request.setCode(code + n);
        request.setCatalogNumber("ZKAT-" + n);
        return substituteService.create(product.getId(), request);
    }

    private static ProductToSubstituteRequest request(Product target, String code, String catalogNumber) {
        ProductToSubstituteRequest request = new ProductToSubstituteRequest();
        request.setTargetProductId(target.getId());
        request.setName("Isto, drugi broj");
        request.setCode(code);
        request.setCatalogNumber(catalogNumber);
        request.setNote("ranije poseban proizvod");
        return request;
    }

    private void reload() {
        entityManager.flush();
        entityManager.clear();
    }
}
