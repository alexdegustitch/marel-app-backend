package com.aleksandarparipovic.marel_app;

import com.aleksandarparipovic.marel_app.product.Product;
import com.aleksandarparipovic.marel_app.product.ProductService;
import com.aleksandarparipovic.marel_app.product.dto.ProductBaseRow;
import com.aleksandarparipovic.marel_app.product.dto.ProductCreateRequest;
import com.aleksandarparipovic.marel_app.product.dto.ProductUpdateRequest;
import com.aleksandarparipovic.marel_app.product.repository.ProductRepository;
import com.aleksandarparipovic.marel_app.product_family.ProductFamily;
import com.aleksandarparipovic.marel_app.product_type.ProductType;
import com.aleksandarparipovic.marel_app.product_type.ProductTypeService;
import com.aleksandarparipovic.marel_app.product_type.dto.ProductTypeUpdateRequest;
import com.aleksandarparipovic.marel_app.search.SearchRequest;
import com.aleksandarparipovic.marel_app.support.AbstractIntegrationTest;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * V113 — a product carries its own family, code and group. While types still
 * exist, one it is in decides the family and the code, and the two never
 * disagree.
 */
@Transactional
class ProductStandsInItsFamilyIT extends AbstractIntegrationTest {

    @Autowired private ProductService productService;
    @Autowired private ProductTypeService typeService;
    @Autowired private ProductRepository productRepository;
    @Autowired private EntityManager em;

    private ProductFamily family;
    private ProductFamily other;
    private String tag;

    @BeforeEach
    void families() {
        tag = "IT" + System.nanoTime();
        family = persist(ProductFamily.builder().name(tag + "-A").build());
        other = persist(ProductFamily.builder().name(tag + "-B").build());
    }

    private <T> T persist(T entity) {
        em.persist(entity);
        em.flush();
        return entity;
    }

    private ProductType type(ProductFamily in) {
        return persist(ProductType.builder().family(in).name(tag + "-tip").code("K" + System.nanoTime()).build());
    }

    private ProductCreateRequest request(String name) {
        ProductCreateRequest request = new ProductCreateRequest();
        request.setProductName(tag + " " + name);
        request.setFamilyId(family.getId());
        return request;
    }

    private ProductBaseRow create(String name, String group) {
        ProductCreateRequest request = request(name);
        request.setProductGroup(group);
        return productService.createProduct(request);
    }

    private static ProductUpdateRequest update(java.util.function.Consumer<ProductUpdateRequest> change) {
        ProductUpdateRequest request = new ProductUpdateRequest();
        change.accept(request);
        return request;
    }

    private List<String> list(String sort, SearchRequest.Direction direction, String group) {
        em.flush();
        SearchRequest request = new SearchRequest();
        SearchRequest.Pagination page = new SearchRequest.Pagination();
        page.setPage(0);
        page.setSize(50);
        request.setPagination(page);
        request.setGlobalSearch(tag);
        SearchRequest.SortField field = new SearchRequest.SortField();
        field.setField(sort);
        field.setDirection(direction);
        request.setSort(List.of(field));
        if (group != null) {
            SearchRequest.FilterField filter = new SearchRequest.FilterField();
            filter.setField("productGroup");
            filter.setOperator(SearchRequest.Operator.EQ);
            filter.setValue(group);
            request.setFilters(List.of(filter));
        }
        return productService.searchAll(request).getContent().stream()
                .map(row -> row.getProductInfo().getProductName().substring(tag.length() + 1)).toList();
    }

    @Test
    @DisplayName("a new product needs a family; an internal one does not")
    void familyIsRequired() {
        ProductCreateRequest bare = request("Bez porodice");
        bare.setFamilyId(null);
        assertThatThrownBy(() -> productService.createProduct(bare))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Porodica je obavezna");

        bare.setVirtual(true);
        assertThat(productService.createProduct(bare).familyId()).isNull();
    }

    @Test
    @DisplayName("family, code, standard and note are the product's own")
    void carriesItsOwnFacts() {
        ProductCreateRequest request = request("Papučica");
        request.setBaseCode(" CESp ");
        request.setStandard("EN 61238");
        request.setNote("  ");
        ProductBaseRow row = productService.createProduct(request);

        assertThat(row.familyName()).isEqualTo(family.getName());
        assertThat(row.productTypeId()).isNull();
        assertThat(row.baseCode()).isEqualTo("CESp");
        assertThat(row.standard()).isEqualTo("EN 61238");
        assertThat(row.note()).isNull();

        ProductBaseRow moved = productService.updateProduct(row.productId(), update(u -> u.setFamilyId(other.getId())));
        assertThat(moved.familyId()).isEqualTo(other.getId());
        assertThatThrownBy(() -> productService.updateProduct(row.productId(), update(u -> u.setFamilyId(0L))))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("a type brings its family and code, keeps them in step, and leaves them behind when removed")
    void typeAndProductNeverDisagree() {
        ProductType type = type(other);
        ProductCreateRequest request = request("U tipu");
        request.setProductTypeId(type.getId());
        request.setBaseCode("DRUGO");
        ProductBaseRow row = productService.createProduct(request);
        assertThat(row.familyId()).isEqualTo(other.getId());
        assertThat(row.baseCode()).isEqualTo(type.getCode());

        assertThatThrownBy(() -> productService.updateProduct(row.productId(), update(u -> u.setFamilyId(family.getId()))))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining(type.getName());
        assertThatThrownBy(() -> productService.updateProduct(row.productId(), update(u -> u.setBaseCode("X"))))
                .isInstanceOf(IllegalArgumentException.class);

        ProductTypeUpdateRequest change = new ProductTypeUpdateRequest();
        change.setFamilyId(family.getId());
        change.setCode("N" + System.nanoTime());
        typeService.update(type.getId(), change);
        em.flush();
        em.clear();
        Product product = productRepository.findById(row.productId()).orElseThrow();
        assertThat(product.getFamily().getId()).isEqualTo(family.getId());
        assertThat(product.getBaseCode()).isEqualTo(change.getCode());

        ProductBaseRow freed = productService.updateProduct(row.productId(), update(u -> u.setProductTypeId(0L)));
        assertThat(freed.productTypeId()).isNull();
        assertThat(freed.familyId()).isEqualTo(family.getId());
        assertThat(freed.baseCode()).isEqualTo(change.getCode());
    }

    @Test
    @DisplayName("sorting by group: no group means its own name; the filter reads it the same way")
    void groupDefaultsToTheName() {
        create("Cev", null);
        create("Z spojnica", tag + " Bakar");
        create("A spojnica", tag + "   bakar ");
        create("Bakar", null);
        create("Alat", null);

        assertThat(list("productGroup", SearchRequest.Direction.ASC, null))
                .containsExactly("Alat", "A spojnica", "Bakar", "Z spojnica", "Cev");
        assertThat(list("productGroup", SearchRequest.Direction.DESC, null))
                .containsExactly("Cev", "A spojnica", "Bakar", "Z spojnica", "Alat");
        assertThat(list("productName", SearchRequest.Direction.ASC, tag + " bakar"))
                .containsExactly("A spojnica", "Bakar", "Z spojnica");

        // Searching and sorting by a column the list does not show.
        assertThat(list("createdAt", SearchRequest.Direction.ASC, null)).hasSize(5);

        // One group, one spelling, and the product merely called that is counted in.
        assertThat(productRepository.findGroups())
                .filteredOn(g -> g.getName().startsWith(tag))
                .singleElement()
                .satisfies(g -> {
                    assertThat(g.getName()).isEqualTo(tag + " Bakar");
                    assertThat(g.getProductCount()).isEqualTo(3);
                });
    }

    @Test
    @DisplayName("renaming a group reaches every product in it; an existing name joins the two")
    void renameGroup() {
        Long a = create("A", tag + " jedan").productId();
        Long b = create("B", tag + " jedan").productId();
        Long c = create("C", tag + " Dva").productId();
        em.flush();

        assertThat(productService.renameGroup(tag + " JEDAN", tag + " Jedan")).isEqualTo(2);
        em.flush();
        assertThat(productRepository.findById(a).orElseThrow().getProductGroup()).isEqualTo(tag + " Jedan");

        assertThat(productService.renameGroup(tag + " Jedan", tag + " dva")).isEqualTo(2);
        em.flush();
        assertThat(productRepository.findAllById(List.of(a, b, c)))
                .allSatisfy(p -> assertThat(p.getProductGroup()).isEqualTo(tag + " Dva"));

        ProductBaseRow alone = productService.updateProduct(a, update(u -> u.setProductGroup("")));
        assertThat(alone.productGroup()).isNull();
    }
}
