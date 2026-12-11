package com.aleksandarparipovic.marel_app;

import com.aleksandarparipovic.marel_app.file.FileMetadata;
import com.aleksandarparipovic.marel_app.image.Image;
import com.aleksandarparipovic.marel_app.product.Product;
import com.aleksandarparipovic.marel_app.product.ProductCardDetailsService;
import com.aleksandarparipovic.marel_app.product.ProductService;
import com.aleksandarparipovic.marel_app.product.dto.ProductCardDetails;
import com.aleksandarparipovic.marel_app.product.dto.ProductWithOperationListRow;
import com.aleksandarparipovic.marel_app.product_family.ProductFamily;
import com.aleksandarparipovic.marel_app.product_substitute.ProductSubstitute;
import com.aleksandarparipovic.marel_app.product_type.ProductType;
import com.aleksandarparipovic.marel_app.production_order.ProductionOrder;
import com.aleksandarparipovic.marel_app.production_order.ProductionOrderStatus;
import com.aleksandarparipovic.marel_app.production_order_line_item.ProductionOrderLineItem;
import com.aleksandarparipovic.marel_app.search.SearchRequest;
import com.aleksandarparipovic.marel_app.support.AbstractIntegrationTest;
import com.aleksandarparipovic.marel_app.support.PayrollScenarioFixture;
import com.aleksandarparipovic.marel_app.variant_attribute.VariantAttribute;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * What the catalogue card shows beyond the row. Each fact has a way to be
 * wrong that a screen would not reveal: a delivered order counted as active, an
 * expired substitute offered, an archived attribute named, the wrong photo.
 */
@Transactional
class ProductCardDetailsIT extends AbstractIntegrationTest {

    @Autowired private ProductCardDetailsService cardDetailsService;
    @Autowired private ProductService productService;
    @Autowired private PayrollScenarioFixture fixture;
    @Autowired private EntityManager em;

    private Product product() {
        return fixture.product("IT-Kartica-" + System.nanoTime());
    }

    private ProductType typeOf(Product product) {
        ProductFamily family = ProductFamily.builder().name("IT-Fam-" + System.nanoTime()).build();
        em.persist(family);
        ProductType type = ProductType.builder()
                .family(family).name("IT-Tip-" + System.nanoTime()).code("T" + System.nanoTime()).build();
        em.persist(type);
        product.setProductType(type);
        em.flush();
        return type;
    }

    private ProductCardDetails detailsOf(Product product) {
        em.flush();
        return cardDetailsService.forProducts(List.of(product.getId())).get(product.getId());
    }

    private ProductionOrder order(ProductionOrderStatus status) {
        ProductionOrder order = ProductionOrder.builder()
                .code("KART-" + System.nanoTime()).name("Nalog").status(status)
                .testingRequired(false).isHighPriority(false).isAnnounced(false)
                .hasSuccessiveDeliveries(false).isActive(true).build();
        em.persist(order);
        return order;
    }

    private void line(ProductionOrder order, Product product, int lineOrder, boolean active) {
        ProductionOrderLineItem item = new ProductionOrderLineItem();
        item.setProductionOrder(order);
        item.setProduct(product);
        item.setQuantity(1);
        item.setLineOrder(lineOrder);
        item.setIsActive(active);
        em.persist(item);
    }

    private Long image(Product product, int sortOrder, boolean primary) {
        FileMetadata file = FileMetadata.builder()
                .storageKey("it/" + System.nanoTime()).contentType("image/png").build();
        em.persist(file);
        em.persist(Image.builder().product(product).file(file).sortOrder(sortOrder).isPrimary(primary).build());
        return file.getId();
    }

    private void substitute(Product product, String name, boolean active, LocalDate from, LocalDate to) {
        em.persist(ProductSubstitute.builder()
                .product(product).name(name).code(name + System.nanoTime())
                .catalogNumber("K" + System.nanoTime())
                .isActive(active).validFrom(from).validTo(to).build());
    }

    @Test
    @DisplayName("a bare product has an entry with nothing in it")
    void bareProduct() {
        ProductCardDetails details = detailsOf(product());

        assertThat(details.productTypeId()).isNull();
        assertThat(details.familyId()).isNull();
        assertThat(details.imageFileId()).isNull();
        assertThat(details.activeOrderCount()).isZero();
        assertThat(details.substitutes()).isEmpty();
        assertThat(details.variantAttributes()).isEmpty();
        assertThat(cardDetailsService.forProducts(List.of())).isEmpty();
    }

    @Test
    @DisplayName("active orders: CREATED only, live lines only, an order counts once")
    void activeOrders() {
        Product product = product();
        Product other = product();
        ProductionOrder twice = order(ProductionOrderStatus.CREATED);
        line(twice, product, 1, true);
        line(twice, product, 2, true);
        line(twice, other, 3, true);
        line(order(ProductionOrderStatus.CREATED), product, 1, true);
        line(order(ProductionOrderStatus.CREATED), product, 1, false);
        line(order(ProductionOrderStatus.DELIVERED), product, 1, true);
        em.flush();

        Map<Long, ProductCardDetails> details =
                cardDetailsService.forProducts(List.of(product.getId(), other.getId()));
        assertThat(details.get(product.getId()).activeOrderCount()).isEqualTo(2);
        assertThat(details.get(other.getId()).activeOrderCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("the photo is the starred one, else the first in order")
    void photo() {
        Product starred = product();
        image(starred, 0, false);
        Long star = image(starred, 1, true);
        assertThat(detailsOf(starred).imageFileId()).isEqualTo(star);

        Product unstarred = product();
        image(unstarred, 2, false);
        Long first = image(unstarred, 1, false);
        assertThat(detailsOf(unstarred).imageFileId()).isEqualTo(first);
    }

    @Test
    @DisplayName("the type's photo comes along for the card to stand in with, apart from the product's own")
    void typePhoto() {
        Product product = product();
        ProductType type = typeOf(product);
        FileMetadata file = FileMetadata.builder().storageKey("it/tip-" + System.nanoTime()).contentType("image/png").build();
        em.persist(file);
        em.persist(Image.builder().productType(type).file(file).isPrimary(true).sortOrder(0).build());

        ProductCardDetails details = detailsOf(product);
        assertThat(details.imageFileId()).isNull();
        assertThat(details.typeImageFileId()).isEqualTo(file.getId());
        assertThat(detailsOf(product()).typeImageFileId()).isNull();
    }

    @Test
    @DisplayName("substitutes: only the ones that can be ordered today")
    void substitutes() {
        Product product = product();
        LocalDate today = LocalDate.now();
        substitute(product, "Vazeci", true, today, null);
        substitute(product, "Iskljucen", false, null, null);
        substitute(product, "Istekao", true, null, today.minusDays(1));
        substitute(product, "Buduci", true, today.plusDays(1), null);

        assertThat(detailsOf(product).substitutes())
                .singleElement()
                .satisfies(row -> {
                    assertThat(row.name()).isEqualTo("Vazeci");
                    assertThat(row.catalogNumber()).startsWith("K");
                });
    }

    @Test
    @DisplayName("variant attributes come from the type, live ones only, in display order")
    void variantAttributes() {
        Product product = product();
        ProductType type = typeOf(product);
        VariantAttribute second = VariantAttribute.builder()
                .productType(type).name("Navrtka").sortOrder(2).build();
        VariantAttribute first = VariantAttribute.builder()
                .productType(type).name("Šraf").sortOrder(1).build();
        VariantAttribute gone = VariantAttribute.builder()
                .productType(type).name("Ukinut").sortOrder(3).build();
        em.persist(second);
        em.persist(first);
        em.persist(gone);
        em.flush();
        gone.archive();

        ProductCardDetails details = detailsOf(product);
        assertThat(details.productTypeId()).isEqualTo(type.getId());
        assertThat(details.productTypeCode()).isEqualTo(type.getCode());
        assertThat(details.familyId()).isEqualTo(type.getFamily().getId());
        assertThat(details.variantAttributes())
                .extracting(ProductCardDetails.VariantAttributeName::name)
                .containsExactly("Šraf", "Navrtka");
    }

    @Test
    @DisplayName("the catalogue search carries the card details on every row")
    void searchCarriesDetails() {
        Product product = product();
        line(order(ProductionOrderStatus.CREATED), product, 1, true);
        em.flush();

        SearchRequest request = new SearchRequest();
        SearchRequest.Pagination pagination = new SearchRequest.Pagination();
        pagination.setPage(0);
        pagination.setSize(10);
        request.setPagination(pagination);
        request.setGlobalSearch(product.getProductName());

        assertThat(productService.searchAll(request).getContent())
                .singleElement()
                .extracting(ProductWithOperationListRow::getCardDetails)
                .satisfies(details -> assertThat(details.activeOrderCount()).isEqualTo(1));
    }
}
