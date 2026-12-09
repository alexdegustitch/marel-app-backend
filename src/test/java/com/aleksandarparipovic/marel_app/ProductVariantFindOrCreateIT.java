package com.aleksandarparipovic.marel_app;

import com.aleksandarparipovic.marel_app.common.ConflictException;
import com.aleksandarparipovic.marel_app.product.Product;
import com.aleksandarparipovic.marel_app.product.repository.ProductRepository;
import com.aleksandarparipovic.marel_app.product_family.ProductFamily;
import com.aleksandarparipovic.marel_app.product_family.ProductFamilyRepository;
import com.aleksandarparipovic.marel_app.product_type.ProductType;
import com.aleksandarparipovic.marel_app.product_type.ProductTypeRepository;
import com.aleksandarparipovic.marel_app.product_variant.ProductVariantService;
import com.aleksandarparipovic.marel_app.product_variant.dto.ProductVariantDtos.ProductVariantCreateRequest;
import com.aleksandarparipovic.marel_app.product_variant.dto.ProductVariantDtos.ProductVariantDto;
import com.aleksandarparipovic.marel_app.support.AbstractIntegrationTest;
import com.aleksandarparipovic.marel_app.support.PayrollScenarioFixture;
import com.aleksandarparipovic.marel_app.variant_attribute.VariantAttribute;
import com.aleksandarparipovic.marel_app.variant_attribute.VariantAttributeOption;
import com.aleksandarparipovic.marel_app.variant_attribute.VariantAttributeOptionRepository;
import com.aleksandarparipovic.marel_app.variant_attribute.VariantAttributeRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Find-or-create by values — the order forms' path, now that the Varijante
 * panel is gone: the same combination always answers with the SAME row, and a
 * new combination materialises exactly once, invariants included.
 */
@Transactional
class ProductVariantFindOrCreateIT extends AbstractIntegrationTest {

    @Autowired private ProductVariantService variantService;
    @Autowired private PayrollScenarioFixture fixture;
    @Autowired private ProductRepository productRepository;
    @Autowired private ProductTypeRepository typeRepository;
    @Autowired private ProductFamilyRepository familyRepository;
    @Autowired private VariantAttributeRepository attributeRepository;
    @Autowired private VariantAttributeOptionRepository optionRepository;

    private VariantAttributeOption pa;
    private VariantAttributeOption prohrom;
    private VariantAttributeOption geomet;

    private Product typedProduct() {
        ProductFamily family = familyRepository.saveAndFlush(
                ProductFamily.builder().name("IT-Fam-foc-" + System.nanoTime()).build());
        ProductType type = typeRepository.saveAndFlush(ProductType.builder()
                .family(family)
                .name("IT-Tip-foc-" + System.nanoTime())
                .code("ITFOC" + System.nanoTime())
                .build());
        VariantAttribute navrtka = attributeRepository.saveAndFlush(VariantAttribute.builder()
                .productType(type).name("Navrtka").required(true).build());
        VariantAttribute sraf = attributeRepository.saveAndFlush(VariantAttribute.builder()
                .productType(type).name("Šraf").required(false).build());
        pa = optionRepository.saveAndFlush(VariantAttributeOption.builder()
                .attribute(navrtka).value("PA").build());
        prohrom = optionRepository.saveAndFlush(VariantAttributeOption.builder()
                .attribute(navrtka).value("Prohrom").build());
        geomet = optionRepository.saveAndFlush(VariantAttributeOption.builder()
                .attribute(sraf).value("Geomet").build());

        Product product = fixture.product("IT-Proizvod-foc-" + System.nanoTime());
        product.setProductType(type);
        return productRepository.saveAndFlush(product);
    }

    @Test
    @DisplayName("a new combination materialises once, and the same values answer with the same row")
    void idempotent() {
        Product product = typedProduct();

        ProductVariantDto first = variantService.findOrCreate(
                product.getId(), List.of(pa.getId(), geomet.getId()));
        ProductVariantDto again = variantService.findOrCreate(
                product.getId(), List.of(geomet.getId(), pa.getId())); // order of values is irrelevant

        assertThat(again.getId()).isEqualTo(first.getId());
        assertThat(first.getValuesLabel()).contains("PA").contains("Geomet");
        assertThat(variantService.listForProduct(product.getId(), true)).hasSize(1);
    }

    @Test
    @DisplayName("an existing hand-made variant is reused, its label untouched")
    void reusesExisting() {
        Product product = typedProduct();
        ProductVariantCreateRequest request = new ProductVariantCreateRequest();
        request.setLabel("Laka varijanta");
        request.setOptionIds(List.of(prohrom.getId()));
        ProductVariantDto handMade = variantService.create(product.getId(), request);

        ProductVariantDto resolved = variantService.findOrCreate(
                product.getId(), List.of(prohrom.getId()));

        assertThat(resolved.getId()).isEqualTo(handMade.getId());
        assertThat(resolved.getLabel()).isEqualTo("Laka varijanta");
    }

    @Test
    @DisplayName("the create invariants still hold: a required attribute cannot stay open")
    void invariantsHold() {
        Product product = typedProduct();

        assertThatThrownBy(() ->
                variantService.findOrCreate(product.getId(), List.of(geomet.getId())))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("Navrtka");
    }
}
