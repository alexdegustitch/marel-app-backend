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
 * V93 — an operation name may repeat on a product for ANOTHER set of
 * attribute values ("Livenje" for Z duga and for Z), never for the same one.
 */
@Transactional
class OperationNameRepeatsForAnotherValueSetIT extends AbstractIntegrationTest {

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
                ProductFamily.builder().name("IT-Fam-oprep-" + System.nanoTime()).build());
        type = typeRepository.saveAndFlush(ProductType.builder()
                .family(family).name("IT-Tip-oprep").code("ITOPREP").build());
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
        product = typed("IT-Proizvod-oprep");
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
    @DisplayName("the same name for another set of values is allowed")
    void sameNameOtherValues() {
        Operation first = create(product, "Livenje", zDuga.getId());
        Operation second = create(product, "Livenje", z.getId());
        Operation unbound = create(product, "Livenje");

        assertThat(first.getBindingSignature()).isEqualTo(String.valueOf(zDuga.getId()));
        assertThat(second.getBindingSignature()).isEqualTo(String.valueOf(z.getId()));
        assertThat(unbound.getBindingSignature()).isEmpty();
    }

    @Test
    @DisplayName("the signature is the sorted value ids, whatever order they came in")
    void signatureSorted() {
        Operation operation = create(product, "Montaža", geomet.getId(), z.getId());
        long low = Math.min(geomet.getId(), z.getId());
        long high = Math.max(geomet.getId(), z.getId());
        assertThat(operation.getBindingSignature()).isEqualTo(low + "," + high);
    }

    @Test
    @DisplayName("the same name for the same values is refused, naming it (case-insensitive)")
    void sameNameSameValuesRefused() {
        create(product, "Livenje", z.getId());

        assertThatThrownBy(() -> create(product, "LIVENJE", z.getId()))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("„LIVENJE“")
                .hasMessageContaining("iste vrednosti atributa");
    }

    @Test
    @DisplayName("changing the values into a duplicate is refused and nothing changes")
    void bindingIntoDuplicateRefused() {
        create(product, "Livenje", z.getId());
        Operation other = create(product, "Livenje", zDuga.getId());

        assertThatThrownBy(() -> operationService.setBinding(other.getId(), List.of(z.getId())))
                .isInstanceOf(ConflictException.class);
        assertThat(operationRepository.findById(other.getId()).orElseThrow().getBindingSignature())
                .isEqualTo(String.valueOf(zDuga.getId()));
    }

    @Test
    @DisplayName("a rename into the same name and values is refused; into another value set it is fine")
    void renameRules() {
        create(product, "Livenje", z.getId());
        Operation sameValues = create(product, "Odvajanje", z.getId());
        Operation otherValues = create(product, "Brizganje", zDuga.getId());

        assertThatThrownBy(() -> operationService.renameOperation(sameValues.getId(), "Livenje"))
                .isInstanceOf(ConflictException.class);

        operationService.renameOperation(otherValues.getId(), "Livenje");
        entityManager.flush();
        assertThat(operationRepository.findById(otherValues.getId()).orElseThrow().getOpName())
                .isEqualTo("Livenje");
    }

    @Test
    @DisplayName("copy to another product of the type skips only a name already there for the same values")
    void copySkipsOnlySameValues() {
        Product target = typed("IT-Cilj-oprep");
        create(target, "Livenje", zDuga.getId());
        Operation sameValues = create(product, "Livenje", zDuga.getId());
        Operation otherValues = create(product, "Livenje 2", z.getId());
        operationService.renameOperation(otherValues.getId(), "Livenje");
        entityManager.flush();

        CopyOperationsRequest request = new CopyOperationsRequest();
        request.setTargetProductId(target.getId());
        request.setOperationIds(List.of(sameValues.getId(), otherValues.getId()));
        var result = operationService.copyOperationsToProduct(request);

        assertThat(result.copied()).containsExactly("Livenje");
        assertThat(result.skipped()).containsExactly("Livenje");
    }

    @Test
    @DisplayName("the database itself refuses a same-name same-values pair (index backstop)")
    void indexBackstop() {
        Operation first = create(product, "Livenje", z.getId());
        Operation second = create(product, "Livenje", zDuga.getId());
        assertThatThrownBy(() -> {
            jdbc.update("update operations set binding_signature = ? where id = ?",
                    first.getBindingSignature(), second.getId());
        }).isInstanceOf(DataIntegrityViolationException.class);
    }
}
