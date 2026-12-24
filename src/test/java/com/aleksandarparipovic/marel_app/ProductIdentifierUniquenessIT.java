package com.aleksandarparipovic.marel_app;

import com.aleksandarparipovic.marel_app.common.ConflictException;
import com.aleksandarparipovic.marel_app.product.ProductService;
import com.aleksandarparipovic.marel_app.product.dto.ProductBaseRow;
import com.aleksandarparipovic.marel_app.product.dto.ProductCreateRequest;
import com.aleksandarparipovic.marel_app.product.dto.ProductUpdateRequest;
import com.aleksandarparipovic.marel_app.product_substitute.ProductSubstituteService;
import com.aleksandarparipovic.marel_app.product_substitute.dto.ProductSubstituteDtos.ProductSubstituteCreateRequest;
import com.aleksandarparipovic.marel_app.support.AbstractIntegrationTest;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * A catalogue number (and a product code) belongs to ONE product, live or
 * archived — and a refusal says which product holds it.
 *
 * <p>The database index already forbade an archived product's number; what
 * these tests pin is the sentence: before, the check looked only at live
 * products and the user got the generic "conflicts with an existing record".
 * Substitute codes live in another table, so for them the check is the only
 * guard at all.
 */
@Transactional
class ProductIdentifierUniquenessIT extends AbstractIntegrationTest {

    private static final AtomicInteger COUNTER = new AtomicInteger();

    @Autowired private ProductService productService;
    @Autowired private ProductSubstituteService substituteService;
    @Autowired private EntityManager entityManager;

    @Test
    @DisplayName("a new product cannot take an ARCHIVED product's catalogue number, and is told which one")
    void createRefusesArchivedCatalogNumber() {
        String number = unique("KAT");
        Long archivedId = create("Arhivirana stezaljka " + n(), null, number).productId();
        archive(archivedId);

        assertThatThrownBy(() -> create("Nova stezaljka " + n(), null, number.toLowerCase()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("arhivirani proizvod")
                .hasMessageContaining("Arhivirana stezaljka")
                .hasMessageContaining("Vratite taj proizvod iz arhive");
    }

    @Test
    @DisplayName("a new product cannot take a LIVE product's catalogue number, in any letter case")
    void createRefusesLiveCatalogNumber() {
        String number = unique("KAT");
        create("Živa stezaljka " + n(), null, number);

        assertThatThrownBy(() -> create("Druga stezaljka " + n(), null, " " + number.toLowerCase() + " "))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("već ima proizvod")
                .hasMessageContaining("Živa stezaljka")
                .hasMessageNotContaining("arhivirani");
    }

    @Test
    @DisplayName("changing a catalogue number to an archived product's is refused; keeping one's own is fine")
    void updateRefusesArchivedButKeepsOwn() {
        String taken = unique("KAT");
        Long archivedId = create("Stara spojnica " + n(), null, taken).productId();
        archive(archivedId);

        String own = unique("KAT");
        Long productId = create("Nova spojnica " + n(), null, own).productId();

        ProductUpdateRequest toTaken = new ProductUpdateRequest();
        toTaken.setCatalogNumber(taken);
        assertThatThrownBy(() -> productService.updateProduct(productId, toTaken))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("arhivirani proizvod")
                .hasMessageContaining("Stara spojnica");

        // The product's own number does not collide with itself.
        ProductUpdateRequest same = new ProductUpdateRequest();
        same.setCatalogNumber(own.toLowerCase());
        assertThat(productService.updateProduct(productId, same).catalogNumber())
                .isEqualToIgnoringCase(own);
    }

    @Test
    @DisplayName("an archived product's CODE is refused the same way, on create and on edit")
    void productCodeOfArchivedIsRefused() {
        String code = unique("KOD");
        Long archivedId = create("Arhivirani nosač " + n(), code, null).productId();
        archive(archivedId);

        assertThatThrownBy(() -> create("Novi nosač " + n(), code, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Kod")
                .hasMessageContaining("arhivirani proizvod")
                .hasMessageContaining("Arhivirani nosač");

        Long productId = create("Treći nosač " + n(), unique("KOD"), null).productId();
        ProductUpdateRequest toTaken = new ProductUpdateRequest();
        toTaken.setProductCode(code);
        assertThatThrownBy(() -> productService.updateProduct(productId, toTaken))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("arhivirani proizvod");
    }

    @Test
    @DisplayName("a substitute cannot take an archived product's catalogue number; its code may repeat another product's (V98)")
    void substituteRefusesArchivedProductCatalogNumber() {
        String number = unique("KAT");
        String code = unique("KOD");
        Long archivedId = create("Arhivirana obujmica " + n(), code, number).productId();
        archive(archivedId);
        Long ownerId = create("Glavna obujmica " + n(), unique("KOD"), null).productId();

        assertThatThrownBy(() -> substituteService.create(ownerId, substitute(unique("SK"), number)))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("arhivirani proizvod")
                .hasMessageContaining("Arhivirana obujmica");

        // The code is unique only within the substitute's own product.
        assertThat(substituteService.create(ownerId, substitute(code, unique("KAT"))).getCode())
                .isEqualTo(code);
    }

    @Test
    @DisplayName("products without a catalogue number never collide with each other")
    void blankCatalogNumbersDoNotCollide() {
        create("Bez broja A " + n(), null, null);
        create("Bez broja B " + n(), null, "  ");
        // No exception is the assertion; both exist.
        assertThat(n()).isPositive();
    }

    // ── Helpers ──────────────────────────────────────────────────────────────

    private ProductBaseRow create(String name, String code, String catalogNumber) {
        ProductCreateRequest request = new ProductCreateRequest();
        request.setProductName(name);
        request.setProductCode(code);
        request.setCatalogNumber(catalogNumber);
        // Internal: the identifiers are what is tested, not the family (V113).
        request.setVirtual(true);
        ProductBaseRow row = productService.createProduct(request);
        entityManager.flush();
        return row;
    }

    /** Archived the way the archive leaves it — the password path is not what is tested here. */
    private void archive(Long productId) {
        entityManager.createNativeQuery(
                        "UPDATE products SET is_active = false, archived_at = now() WHERE id = :id")
                .setParameter("id", productId)
                .executeUpdate();
        entityManager.flush();
        entityManager.clear();
    }

    private static ProductSubstituteCreateRequest substitute(String code, String catalogNumber) {
        ProductSubstituteCreateRequest request = new ProductSubstituteCreateRequest();
        request.setName("Zamenski " + n());
        request.setCode(code);
        request.setCatalogNumber(catalogNumber);
        return request;
    }

    private static int n() {
        return COUNTER.incrementAndGet();
    }

    private static String unique(String prefix) {
        return prefix + "-" + n() + "-" + System.nanoTime();
    }
}
