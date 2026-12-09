package com.aleksandarparipovic.marel_app;

import com.aleksandarparipovic.marel_app.common.ConflictException;
import com.aleksandarparipovic.marel_app.product.Product;
import com.aleksandarparipovic.marel_app.product.ProductService;
import com.aleksandarparipovic.marel_app.product.dto.ProductUpdateRequest;
import com.aleksandarparipovic.marel_app.product.repository.ProductRepository;
import com.aleksandarparipovic.marel_app.product_substitute.ProductSubstitute;
import com.aleksandarparipovic.marel_app.product_substitute.ProductSubstituteRepository;
import com.aleksandarparipovic.marel_app.product_substitute.ProductSubstituteService;
import com.aleksandarparipovic.marel_app.product_substitute.dto.ProductSubstituteDtos.ProductSubstituteCreateRequest;
import com.aleksandarparipovic.marel_app.product_substitute.dto.ProductSubstituteDtos.ProductSubstituteDto;
import com.aleksandarparipovic.marel_app.product_substitute.dto.ProductSubstituteDtos.ProductSubstituteUpdateRequest;
import com.aleksandarparipovic.marel_app.production_order.ProductionOrder;
import com.aleksandarparipovic.marel_app.production_order.ProductionOrderService;
import com.aleksandarparipovic.marel_app.production_order.ProductionOrderStatus;
import com.aleksandarparipovic.marel_app.production_order.dto.LineItemAddRequest;
import com.aleksandarparipovic.marel_app.production_order.dto.ProductionOrderLineItemDto;
import com.aleksandarparipovic.marel_app.production_order.repository.ProductionOrderRepository;
import com.aleksandarparipovic.marel_app.production_order_line_item.ProductionOrderLineItem;
import com.aleksandarparipovic.marel_app.production_order_line_item.repository.ProductionOrderLineItemRepository;
import com.aleksandarparipovic.marel_app.support.AbstractIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Substitute products (V88): a product's other identities — same operations and
 * norms, different code/catalogue number. The invariants worth a test: a code
 * names exactly one live thing GLOBALLY (substitutes vs substitutes, and the
 * cross-table half in BOTH directions), a named substitute must belong to the
 * line's product and pass its three gates (archived / switched off / window),
 * and archiving a product takes its substitutes along while hand-archived ones
 * stay down after the revive.
 */
@Transactional
class ProductSubstituteIT extends AbstractIntegrationTest {

    private static final AtomicInteger COUNTER = new AtomicInteger();

    @Autowired private ProductSubstituteService substituteService;
    @Autowired private ProductSubstituteRepository substituteRepository;
    @Autowired private ProductService productService;
    @Autowired private ProductRepository productRepository;
    @Autowired private ProductionOrderService orderService;
    @Autowired private ProductionOrderRepository orderRepository;
    @Autowired private ProductionOrderLineItemRepository lineItemRepository;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private jakarta.persistence.EntityManager entityManager;

    // ── CRUD and the manual gates ───────────────────────────────────────────

    @Test
    @DisplayName("a substitute is created, edited per field, archived and restored")
    void crudRoundTrip() {
        Product product = aProduct();

        ProductSubstituteDto created = substituteService.create(product.getId(),
                createRequest("Kupčev vijak", code("KV"), null));
        assertThat(created.getName()).isEqualTo("Kupčev vijak");
        assertThat(created.getActive()).isTrue();
        assertThat(created.isInUse()).isFalse();

        ProductSubstituteUpdateRequest patch = new ProductSubstituteUpdateRequest();
        patch.setCatalogNumber("KAT-" + COUNTER.incrementAndGet());
        patch.setValidFrom(LocalDate.of(2026, 1, 1));
        patch.setNote("  uveden januara  ");
        ProductSubstituteDto updated = substituteService.update(created.getId(), patch);
        assertThat(updated.getCatalogNumber()).startsWith("KAT-");
        assertThat(updated.getValidFrom()).isEqualTo(LocalDate.of(2026, 1, 1));
        assertThat(updated.getNote()).isEqualTo("uveden januara");

        substituteService.archive(created.getId());
        assertThat(substituteService.listForProduct(product.getId(), true)).isEmpty();
        assertThat(substituteService.listForProduct(product.getId(), false))
                .singleElement().satisfies(dto -> assertThat(dto.isArchived()).isTrue());

        substituteService.restore(created.getId());
        assertThat(substituteService.listForProduct(product.getId(), true)).hasSize(1);
    }

    @Test
    @DisplayName("code and catalogue number are both required — also when an edit empties one (V98)")
    void identifiersAreRequired() {
        Product product = aProduct();
        ProductSubstituteCreateRequest noCode = new ProductSubstituteCreateRequest();
        noCode.setName("Bez koda");
        noCode.setCatalogNumber("KAT-" + COUNTER.incrementAndGet());
        assertThatThrownBy(() -> substituteService.create(product.getId(), noCode))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Kod zamenskog proizvoda je obavezan");

        ProductSubstituteCreateRequest noCatalog = new ProductSubstituteCreateRequest();
        noCatalog.setName("Bez kataloškog broja");
        noCatalog.setCode(code("BK"));
        assertThatThrownBy(() -> substituteService.create(product.getId(), noCatalog))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Kataloški broj zamenskog proizvoda je obavezan");

        ProductSubstituteDto created = substituteService.create(product.getId(),
                createRequest("Oba", code("SK"), null));
        ProductSubstituteUpdateRequest emptying = new ProductSubstituteUpdateRequest();
        emptying.setCatalogNumber("   ");
        assertThatThrownBy(() -> substituteService.update(created.getId(), emptying))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Kataloški broj zamenskog proizvoda je obavezan");
    }

    @Test
    @DisplayName("the window must be ordered")
    void windowMustBeOrdered() {
        Product product = aProduct();
        ProductSubstituteCreateRequest request = createRequest("Prozor", code("PZ"), null);
        request.setValidFrom(LocalDate.of(2026, 6, 1));
        request.setValidTo(LocalDate.of(2026, 5, 1));
        assertThatThrownBy(() -> substituteService.create(product.getId(), request))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("važi do");
    }

    // ── Uniqueness: the code within the product, the catalogue number globally ──

    @Test
    @DisplayName("a code is unique within its product only (V98): other products may repeat it")
    void codeIsUniqueWithinProduct() {
        Product product = aProduct();
        Product other = aProduct();
        String taken = code("DUP");
        substituteService.create(product.getId(), createRequest("Prvi", taken, null));

        // the same product, case-insensitively — refused
        assertThatThrownBy(() -> substituteService.create(product.getId(),
                createRequest("Drugi", taken.toLowerCase(), null)))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("u okviru proizvoda");

        // another product may carry a substitute with the same code
        assertThat(substituteService.create(other.getId(), createRequest("Kod drugog", taken, null)).getCode())
                .isEqualTo(taken);

        // the product's OWN code — refused
        assertThatThrownBy(() -> substituteService.create(product.getId(),
                createRequest("Treći", product.getProductCode(), null)))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("kod samog proizvoda");

        // ANOTHER product's code — allowed
        assertThat(substituteService.create(product.getId(),
                createRequest("Četvrti", other.getProductCode(), null)).getCode())
                .isEqualTo(other.getProductCode());

        // a product taking its OWN substitute's code — refused
        ProductUpdateRequest ownPatch = new ProductUpdateRequest();
        ownPatch.setProductCode(taken);
        assertThatThrownBy(() -> productService.updateProduct(product.getId(), ownPatch))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Zamenski proizvod ovog proizvoda");

        // a product taking ANOTHER product's substitute code — allowed
        Product third = aProduct();
        ProductUpdateRequest foreignPatch = new ProductUpdateRequest();
        foreignPatch.setProductCode(taken);
        productService.updateProduct(third.getId(), foreignPatch);
        assertThat(productRepository.findById(third.getId()).orElseThrow().getProductCode()).isEqualTo(taken);

        // an archived holder frees the code within the product ...
        ProductSubstituteDto first = substituteService.listForProduct(product.getId(), false).get(0);
        substituteService.archive(first.getId());
        assertThat(substituteService.create(product.getId(), createRequest("Posle arhive", taken, null)).getCode())
                .isEqualTo(taken);
        // ... and the archived one can no longer come back under it
        assertThatThrownBy(() -> substituteService.restore(first.getId()))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    @DisplayName("the catalogue number holds the same contract")
    void catalogNumberIsGloballyUnique() {
        Product product = aProduct();
        Product other = aProduct();
        String taken = "KAT-" + COUNTER.incrementAndGet();
        substituteService.create(product.getId(), createRequest("Prvi", null, taken));

        // across products too — the catalogue number is the system-wide identity
        assertThatThrownBy(() -> substituteService.create(other.getId(),
                createRequest("Drugi", null, taken)))
                .isInstanceOf(ConflictException.class);

        ProductUpdateRequest productPatch = new ProductUpdateRequest();
        productPatch.setCatalogNumber(taken);
        assertThatThrownBy(() -> productService.updateProduct(product.getId(), productPatch))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Zamenski proizvod");
    }

    // ── Order lines name the identity ───────────────────────────────────────

    @Test
    @DisplayName("an order line carries the substitute and the DTO spells its identity out")
    void orderLineNamesTheSubstitute() {
        Product product = aProduct();
        ProductSubstituteDto substitute = substituteService.create(product.getId(),
                createRequest("Kupčev naziv", code("KN"), "KAT-" + COUNTER.incrementAndGet()));
        ProductionOrder order = anOrder(product, 10);

        List<ProductionOrderLineItemDto> items = orderService.addLineItem(order.getId(),
                        new LineItemAddRequest(product.getId(), null, substitute.getId(), 5, null, null, null, null))
                .lineItems();

        ProductionOrderLineItemDto line = items.stream()
                .filter(i -> substitute.getId().equals(i.productSubstituteId()))
                .findFirst().orElseThrow();
        assertThat(line.productSubstituteName()).isEqualTo("Kupčev naziv");
        assertThat(line.productSubstituteCode()).isEqualTo(substitute.getCode());
        assertThat(line.productSubstituteCatalogNumber()).isEqualTo(substitute.getCatalogNumber());

        // and it is now "in use", which the panel shows
        assertThat(substituteService.listForProduct(product.getId(), false).get(0).isInUse()).isTrue();

        // growing a line must match the identity too
        assertThatThrownBy(() -> orderService.addLineItem(order.getId(),
                new LineItemAddRequest(product.getId(), null, null, 3, null, null, null, line.id())))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    @DisplayName("a substitute of another product is refused — the composite FK's sentence, said early")
    void foreignSubstituteIsRefused() {
        Product product = aProduct();
        Product other = aProduct();
        ProductSubstituteDto foreign = substituteService.create(other.getId(),
                createRequest("Tuđi", code("TU"), null));
        ProductionOrder order = anOrder(product, 10);

        assertThatThrownBy(() -> orderService.addLineItem(order.getId(),
                new LineItemAddRequest(product.getId(), null, foreign.getId(), 5, null, null, null, null)))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("ne pripada");
    }

    @Test
    @DisplayName("archived, switched off or out of window: no NEW lines, old lines untouched")
    void gatesStopNewLinesOnly() {
        Product product = aProduct();
        ProductionOrder order = anOrder(product, 10);

        ProductSubstituteDto archived = substituteService.create(product.getId(),
                createRequest("Arhiviran", code("AR"), null));
        orderService.addLineItem(order.getId(),
                new LineItemAddRequest(product.getId(), null, archived.getId(), 2, null, null, null, null));
        substituteService.archive(archived.getId());
        assertThatThrownBy(() -> orderService.addLineItem(order.getId(),
                new LineItemAddRequest(product.getId(), null, archived.getId(), 2, null, null, null, null)))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("arhiviran");
        // the line written before the archive still holds it
        assertThat(lineItemRepository.findByProductionOrder_IdAndIsActiveIsTrueOrderByLineOrderAsc(order.getId())
                .stream().filter(li -> li.getProductSubstitute() != null).count()).isEqualTo(1);

        ProductSubstituteCreateRequest off = createRequest("Isključen", code("IS"), null);
        off.setActive(false);
        ProductSubstituteDto inactive = substituteService.create(product.getId(), off);
        assertThatThrownBy(() -> orderService.addLineItem(order.getId(),
                new LineItemAddRequest(product.getId(), null, inactive.getId(), 2, null, null, null, null)))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("isključen");

        ProductSubstituteCreateRequest expired = createRequest("Istekao", code("IT"), null);
        expired.setValidTo(LocalDate.now().minusDays(1));
        ProductSubstituteDto past = substituteService.create(product.getId(), expired);
        assertThatThrownBy(() -> orderService.addLineItem(order.getId(),
                new LineItemAddRequest(product.getId(), null, past.getId(), 2, null, null, null, null)))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("periodu važenja");
    }

    // ── The archive cascade ─────────────────────────────────────────────────

    @Test
    @DisplayName("archiving a product takes its substitutes along; the revive wakes only those")
    void productArchiveCascades() {
        Product product = aProduct();
        ProductSubstituteDto cascaded = substituteService.create(product.getId(),
                createRequest("Sa proizvodom", code("SP"), null));
        ProductSubstituteDto byHand = substituteService.create(product.getId(),
                createRequest("Ručno", code("RU"), null));
        substituteService.archive(byHand.getId());
        entityManager.flush();

        // the products trigger fires on is_active, like the operations cascade
        jdbc.update("UPDATE products SET is_active = false WHERE id = ?", product.getId());
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM product_substitutes WHERE product_id = ? AND archived_at IS NOT NULL",
                Long.class, product.getId())).isEqualTo(2);

        jdbc.update("UPDATE products SET is_active = true WHERE id = ?", product.getId());
        assertThat(jdbc.queryForObject(
                "SELECT archived_at IS NULL FROM product_substitutes WHERE id = ?",
                Boolean.class, cascaded.getId())).isTrue();
        // the hand-archived one stays down
        assertThat(jdbc.queryForObject(
                "SELECT archived_at IS NULL FROM product_substitutes WHERE id = ?",
                Boolean.class, byHand.getId())).isFalse();
    }

    // ── builders ────────────────────────────────────────────────────────────

    private Product aProduct() {
        int n = COUNTER.incrementAndGet();
        Product product = new Product();
        product.setProductName("Zamenski test proizvod " + n + "-" + System.nanoTime());
        product.setProductCode("ZTP-" + n + "-" + System.nanoTime());
        product.setActive(true);
        return productRepository.save(product);
    }

    private ProductionOrder anOrder(Product product, int quantity) {
        int n = COUNTER.incrementAndGet();
        ProductionOrder order = orderRepository.save(ProductionOrder.builder()
                .code("SUB-" + n + "-" + System.nanoTime())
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
        item.setQuantity(quantity);
        item.setLineOrder(1);
        item.setIsActive(true);
        lineItemRepository.save(item);
        return order;
    }

    /** Both identifiers are required (V98): a null one is filled with a unique value. */
    private static ProductSubstituteCreateRequest createRequest(String name, String code, String catalogNumber) {
        ProductSubstituteCreateRequest request = new ProductSubstituteCreateRequest();
        request.setName(name);
        request.setCode(code != null ? code : code("SUBK"));
        request.setCatalogNumber(catalogNumber != null ? catalogNumber : "KAT-" + COUNTER.incrementAndGet() + "-" + System.nanoTime());
        return request;
    }

    private static String code(String prefix) {
        return prefix + "-" + COUNTER.incrementAndGet() + "-" + System.nanoTime();
    }
}
