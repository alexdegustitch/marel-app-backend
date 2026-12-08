package com.aleksandarparipovic.marel_app;

import com.aleksandarparipovic.marel_app.operation.Operation;
import com.aleksandarparipovic.marel_app.operation.OperationService;
import com.aleksandarparipovic.marel_app.operation.dto.OperationBasicInfoDto;
import com.aleksandarparipovic.marel_app.operation.dto.OperationCreateRequest;
import com.aleksandarparipovic.marel_app.operation.dto.OperationDto;
import com.aleksandarparipovic.marel_app.operation.repository.OperationRepository;
import com.aleksandarparipovic.marel_app.product.Product;
import com.aleksandarparipovic.marel_app.product.repository.ProductRepository;
import com.aleksandarparipovic.marel_app.product_family.ProductFamily;
import com.aleksandarparipovic.marel_app.product_family.ProductFamilyRepository;
import com.aleksandarparipovic.marel_app.product_type.ProductType;
import com.aleksandarparipovic.marel_app.product_type.ProductTypeRepository;
import com.aleksandarparipovic.marel_app.support.AbstractIntegrationTest;
import com.aleksandarparipovic.marel_app.support.PayrollScenarioFixture;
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

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Vlasnik 2026-12-09: the karton offers EVERY operation of the product —
 * also one bound to a value no variant carries yet (variants are made by
 * orders, so such a value was simply never on an order). Before, those were
 * hidden and the work could not be recorded at all.
 */
@Transactional
class KartonOffersEveryBoundOperationIT extends AbstractIntegrationTest {

    @Autowired private OperationService operationService;
    @Autowired private OperationRepository operationRepository;
    @Autowired private ProductRepository productRepository;
    @Autowired private ProductTypeRepository typeRepository;
    @Autowired private ProductFamilyRepository familyRepository;
    @Autowired private VariantAttributeRepository attributeRepository;
    @Autowired private VariantAttributeOptionRepository optionRepository;
    @Autowired private PayrollScenarioFixture fixture;
    @Autowired private EntityManager entityManager;

    private Product product;
    private WorkCodeCategory category;
    private VariantAttributeOption geomet;
    private VariantAttributeOption prohrom;

    @BeforeEach
    void setUp() {
        category = fixture.scenario().build().workCategory();
        ProductFamily family = familyRepository.saveAndFlush(
                ProductFamily.builder().name("IT-Fam-karton-" + System.nanoTime()).build());
        ProductType type = typeRepository.saveAndFlush(ProductType.builder()
                .family(family).name("IT-Tip-karton").code("ITKARTON").build());
        VariantAttribute sraf = attributeRepository.saveAndFlush(VariantAttribute.builder()
                .productType(type).name("Šraf").build());
        geomet = optionRepository.saveAndFlush(VariantAttributeOption.builder()
                .attribute(sraf).value("Geomet").build());
        prohrom = optionRepository.saveAndFlush(VariantAttributeOption.builder()
                .attribute(sraf).value("Prohrom").build());
        Product p = fixture.product("IT-Proizvod-karton");
        p.setProductType(type);
        product = productRepository.saveAndFlush(p);
    }

    private Operation create(String name, Long... optionIds) {
        OperationCreateRequest request = new OperationCreateRequest();
        request.setProductId(product.getId());
        request.setOperationName(name);
        request.setWorkCodeCategoryId(category.getId());
        request.setNormRequired(false);
        request.setVariantAttributeOptionIds(List.of(optionIds));
        Long id = operationService.create(request).getOperationId();
        entityManager.flush();
        return operationRepository.findById(id).orElseThrow();
    }

    private List<Long> karton(Long attributeOptionId) {
        return operationService.getAllOperationsForProduct(product.getId(), LocalDate.now(), attributeOptionId)
                .stream().map(OperationBasicInfoDto::id).toList();
    }

    @Test
    @DisplayName("with no variant at all, the karton still offers the bound operations")
    void offersBoundWithoutVariants() {
        Operation livenje = create("Livenje");
        Operation palGeo = create("Livenje PAL", geomet.getId());
        Operation palPro = create("Livenje PAL", prohrom.getId());

        assertThat(karton(null)).contains(livenje.getId(), palGeo.getId(), palPro.getId());
    }

    @Test
    @DisplayName("the value filter keeps the unbound and those bound to that value")
    void filterStillNarrows() {
        Operation livenje = create("Livenje");
        Operation palGeo = create("Livenje PAL", geomet.getId());
        Operation palPro = create("Livenje PAL", prohrom.getId());

        assertThat(karton(prohrom.getId()))
                .contains(livenje.getId(), palPro.getId())
                .doesNotContain(palGeo.getId());
    }

    @Test
    @DisplayName("the other screens keep SPEC 5.1: a value no live variant carries stays hidden there")
    void otherScreensUnchanged() {
        Operation livenje = create("Livenje");
        Operation palGeo = create("Livenje PAL", geomet.getId());

        List<Long> shown = operationService
                .getAllOperationsForProductDto(product.getId(), LocalDate.now(), null, null)
                .stream().map(OperationDto::getId).toList();
        assertThat(shown).contains(livenje.getId()).doesNotContain(palGeo.getId());
    }
}
