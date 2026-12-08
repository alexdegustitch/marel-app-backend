package com.aleksandarparipovic.marel_app;

import com.aleksandarparipovic.marel_app.display_name.DisplayNameService;
import com.aleksandarparipovic.marel_app.operation.Operation;
import com.aleksandarparipovic.marel_app.operation.OperationService;
import com.aleksandarparipovic.marel_app.operation.dto.OperationCreateRequest;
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
import com.aleksandarparipovic.marel_app.variant_attribute.VariantAttributeService;
import com.aleksandarparipovic.marel_app.variant_attribute.dto.VariantAttributeDtos.VariantAttributeOptionUpdateRequest;
import com.aleksandarparipovic.marel_app.work_code.WorkCodeCategory;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Vlasnik 2026-12-09: an operation bound to attribute values shows their codes
 * beside its name everywhere — „Livenje PAL (GEO)" — unless the name already
 * carries them. Read through {@link DisplayNameService#operationName}, the one
 * door every screen's operation name passes.
 */
@Transactional
class OperationNameShowsValueCodesIT extends AbstractIntegrationTest {

    @Autowired private OperationService operationService;
    @Autowired private OperationRepository operationRepository;
    @Autowired private ProductRepository productRepository;
    @Autowired private ProductTypeRepository typeRepository;
    @Autowired private ProductFamilyRepository familyRepository;
    @Autowired private VariantAttributeRepository attributeRepository;
    @Autowired private VariantAttributeOptionRepository optionRepository;
    @Autowired private VariantAttributeService variantAttributeService;
    @Autowired private DisplayNameService displayNames;
    @Autowired private PayrollScenarioFixture fixture;
    @Autowired private EntityManager entityManager;

    private Product product;
    private WorkCodeCategory category;
    private VariantAttributeOption geomet;
    private VariantAttributeOption prohrom;
    private VariantAttributeOption crvena;

    @BeforeEach
    void setUp() {
        category = fixture.scenario().build().workCategory();
        ProductFamily family = familyRepository.saveAndFlush(
                ProductFamily.builder().name("IT-Fam-codes-" + System.nanoTime()).build());
        ProductType type = typeRepository.saveAndFlush(ProductType.builder()
                .family(family).name("IT-Tip-codes").code("ITCODES").build());
        VariantAttribute sraf = attributeRepository.saveAndFlush(VariantAttribute.builder()
                .productType(type).name("Šraf").build());
        VariantAttribute boja = attributeRepository.saveAndFlush(VariantAttribute.builder()
                .productType(type).name("Boja").build());
        geomet = optionRepository.saveAndFlush(VariantAttributeOption.builder()
                .attribute(sraf).value("Geomet").code("GEO").build());
        prohrom = optionRepository.saveAndFlush(VariantAttributeOption.builder()
                .attribute(sraf).value("Prohrom").build());
        crvena = optionRepository.saveAndFlush(VariantAttributeOption.builder()
                .attribute(boja).value("Crvena").code("CRV").build());
        Product p = fixture.product("IT-Proizvod-codes");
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

    private String shown(Operation operation) {
        return displayNames.operationName(operation.getId(), operation.getOpName());
    }

    @Test
    @DisplayName("bound operations show their codes, ordered by attribute name; unbound ones do not")
    void showsCodes() {
        Operation pal = create("Livenje PAL", geomet.getId());
        Operation both = create("Montaža", geomet.getId(), crvena.getId());
        Operation plain = create("Livenje");

        assertThat(shown(pal)).isEqualTo("Livenje PAL (GEO)");
        // Boja before Šraf — the binding labels' order.
        assertThat(shown(both)).isEqualTo("Montaža (CRV, GEO)");
        assertThat(shown(plain)).isEqualTo("Livenje");
    }

    @Test
    @DisplayName("a value without a code shows by its value")
    void valueWithoutCode() {
        Operation pal = create("Livenje PAL", prohrom.getId());
        assertThat(shown(pal)).isEqualTo("Livenje PAL (Prohrom)");
    }

    @Test
    @DisplayName("a name that already carries the code is left alone")
    void codeAlreadyInTheName() {
        Operation pal = create("Livenje PAL GEO", geomet.getId());
        assertThat(shown(pal)).isEqualTo("Livenje PAL GEO");
    }

    @Test
    @DisplayName("changing the values or the code shows at once")
    void followsChanges() {
        Operation pal = create("Livenje PAL", geomet.getId());
        assertThat(shown(pal)).isEqualTo("Livenje PAL (GEO)");

        operationService.setBinding(pal.getId(), List.of(prohrom.getId()));
        entityManager.flush();
        assertThat(shown(pal)).isEqualTo("Livenje PAL (Prohrom)");

        VariantAttributeOptionUpdateRequest request = new VariantAttributeOptionUpdateRequest();
        request.setCode("PRO");
        variantAttributeService.updateOption(prohrom.getId(), request);
        entityManager.flush();
        assertThat(shown(pal)).isEqualTo("Livenje PAL (PRO)");

        operationService.setBinding(pal.getId(), List.of());
        entityManager.flush();
        assertThat(shown(pal)).isEqualTo("Livenje PAL");
    }

    @Test
    @DisplayName("the stored name never carries the codes")
    void storedNameStaysBare() {
        Operation pal = create("Livenje PAL", geomet.getId());
        assertThat(operationRepository.findById(pal.getId()).orElseThrow().getOpName()).isEqualTo("Livenje PAL");
    }
}
