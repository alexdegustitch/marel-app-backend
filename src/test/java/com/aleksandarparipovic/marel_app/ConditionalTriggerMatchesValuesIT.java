package com.aleksandarparipovic.marel_app;

import com.aleksandarparipovic.marel_app.common.ConflictException;
import com.aleksandarparipovic.marel_app.operation.Operation;
import com.aleksandarparipovic.marel_app.operation.OperationService;
import com.aleksandarparipovic.marel_app.operation.dto.CopyOperationsRequest;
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
import com.aleksandarparipovic.marel_app.work_code.WorkCodeCategory;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * A conditional operation's trigger must be ACTIVE and apply either to every
 * variant (no values) or to EXACTLY the same set of values as the conditional
 * one — "Sečenje lima Z" goes only with "Štancovanje Z" or an Štancovanje for
 * all variants; the name alone proves nothing.
 */
@Transactional
class ConditionalTriggerMatchesValuesIT extends AbstractIntegrationTest {

    @Autowired private OperationService operationService;
    @Autowired private OperationRepository operationRepository;
    @Autowired private ProductRepository productRepository;
    @Autowired private ProductTypeRepository typeRepository;
    @Autowired private ProductFamilyRepository familyRepository;
    @Autowired private VariantAttributeRepository attributeRepository;
    @Autowired private VariantAttributeOptionRepository optionRepository;
    @Autowired private PayrollScenarioFixture fixture;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private EntityManager entityManager;

    private ProductType type;
    private Product product;
    private WorkCodeCategory category;
    private VariantAttributeOption zDuga;
    private VariantAttributeOption z;
    private VariantAttributeOption geomet;

    @BeforeEach
    void setUp() {
        category = fixture.scenario().build().workCategory();
        ProductFamily family = familyRepository.saveAndFlush(
                ProductFamily.builder().name("IT-Fam-ctrig-" + System.nanoTime()).build());
        type = typeRepository.saveAndFlush(ProductType.builder()
                .family(family).name("IT-Tip-ctrig").code("ITCTRIG").build());
        VariantAttribute navrtka = attributeRepository.saveAndFlush(VariantAttribute.builder()
                .productType(type).name("Navrtka").build());
        VariantAttribute sraf = attributeRepository.saveAndFlush(VariantAttribute.builder()
                .productType(type).name("Šraf").build());
        zDuga = optionRepository.saveAndFlush(VariantAttributeOption.builder()
                .attribute(navrtka).value("Z duga").build());
        z = optionRepository.saveAndFlush(VariantAttributeOption.builder()
                .attribute(navrtka).value("Z").build());
        geomet = optionRepository.saveAndFlush(VariantAttributeOption.builder()
                .attribute(sraf).value("Geomet").build());
        product = typed("IT-Proizvod-ctrig");
    }

    private Product typed(String name) {
        Product p = fixture.product(name);
        p.setProductType(type);
        return productRepository.saveAndFlush(p);
    }

    private Operation create(Product target, String name, Long... optionIds) {
        OperationCreateRequest request = new OperationCreateRequest();
        request.setProductId(target.getId());
        request.setOperationName(name);
        request.setWorkCodeCategoryId(category.getId());
        request.setNormRequired(false);
        request.setVariantAttributeOptionIds(List.of(optionIds));
        Long id = operationService.create(request).getOperationId();
        entityManager.flush();
        return operationRepository.findById(id).orElseThrow();
    }

    @Test
    @DisplayName("a trigger with the same values, or with none, is accepted")
    void sameOrNoValuesAccepted() {
        Operation sameValues = create(product, "Štancovanje", z.getId());
        Operation allVariants = create(product, "Štancovanje sve");
        Operation conditional = create(product, "Sečenje lima", z.getId());

        operationService.setDependencies(conditional.getId(), List.of(sameValues.getId(), allVariants.getId()));
        entityManager.flush();

        assertThat(operationRepository.findById(conditional.getId()).orElseThrow().isConditional()).isTrue();
    }

    @Test
    @DisplayName("a trigger with other values is refused, even under the same name")
    void otherValuesRefused() {
        Operation otherValues = create(product, "Štancovanje", zDuga.getId());
        Operation conditional = create(product, "Sečenje lima", z.getId());

        assertThatThrownBy(() -> operationService.setDependencies(conditional.getId(), List.of(otherValues.getId())))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("važi za druge vrednosti atributa");
    }

    @Test
    @DisplayName("a conditional for every variant cannot hang on a trigger for some values")
    void valuedTriggerForUnvaluedConditionalRefused() {
        Operation valued = create(product, "Štancovanje", z.getId());
        Operation conditional = create(product, "Sečenje lima");

        assertThatThrownBy(() -> operationService.setDependencies(conditional.getId(), List.of(valued.getId())))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("an archived trigger is refused")
    void archivedRefused() {
        Operation trigger = create(product, "Štancovanje");
        trigger.archive();
        operationRepository.saveAndFlush(trigger);
        Operation conditional = create(product, "Sečenje lima");

        assertThatThrownBy(() -> operationService.setDependencies(conditional.getId(), List.of(trigger.getId())))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("arhiviran");
    }
}
