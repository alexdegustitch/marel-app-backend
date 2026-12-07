package com.aleksandarparipovic.marel_app;

import com.aleksandarparipovic.marel_app.common.ConflictException;
import com.aleksandarparipovic.marel_app.operation.Operation;
import com.aleksandarparipovic.marel_app.operation.OperationService;
import com.aleksandarparipovic.marel_app.product.Product;
import com.aleksandarparipovic.marel_app.product.repository.ProductRepository;
import com.aleksandarparipovic.marel_app.product_family.ProductFamily;
import com.aleksandarparipovic.marel_app.product_family.ProductFamilyRepository;
import com.aleksandarparipovic.marel_app.product_type.ProductType;
import com.aleksandarparipovic.marel_app.product_type.ProductTypeRepository;
import com.aleksandarparipovic.marel_app.product_variant.ProductVariantService;
import com.aleksandarparipovic.marel_app.product_variant.dto.ProductVariantDtos.ProductVariantCreateRequest;
import com.aleksandarparipovic.marel_app.support.AbstractIntegrationTest;
import com.aleksandarparipovic.marel_app.support.PayrollScenarioFixture;
import com.aleksandarparipovic.marel_app.variant_attribute.VariantAttribute;
import com.aleksandarparipovic.marel_app.variant_attribute.VariantAttributeOption;
import com.aleksandarparipovic.marel_app.variant_attribute.VariantAttributeOptionRepository;
import com.aleksandarparipovic.marel_app.variant_attribute.VariantAttributeRepository;
import com.aleksandarparipovic.marel_app.variant_attribute.VariantAttributeService;
import com.aleksandarparipovic.marel_app.variant_attribute.dto.VariantAttributeDtos.VariantAttributeDeletePreview;
import com.aleksandarparipovic.marel_app.variant_attribute.dto.VariantAttributeDtos.VariantAttributeOptionCreateRequest;
import com.aleksandarparipovic.marel_app.variant_attribute.dto.VariantAttributeDtos.VariantAttributeOptionUpdateRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * A variant attribute can be DELETED (not only archived) exactly while nothing
 * uses it: no operation is bound to one of its values and no product variant
 * picked one. Kartoni and orders reach an attribute only through those two.
 */
@Transactional
class VariantAttributeDeletionIT extends AbstractIntegrationTest {

    @Autowired private VariantAttributeService service;
    @Autowired private OperationService operationService;
    @Autowired private ProductVariantService variantService;
    @Autowired private ProductRepository productRepository;
    @Autowired private ProductTypeRepository typeRepository;
    @Autowired private ProductFamilyRepository familyRepository;
    @Autowired private VariantAttributeRepository attributeRepository;
    @Autowired private VariantAttributeOptionRepository optionRepository;
    @Autowired private PayrollScenarioFixture fixture;

    private VariantAttribute navrtka;
    private VariantAttributeOption prohrom;

    private Product typedProduct() {
        ProductFamily family = familyRepository.saveAndFlush(
                ProductFamily.builder().name("IT-Fam-vadel-" + System.nanoTime()).build());
        ProductType type = typeRepository.saveAndFlush(ProductType.builder()
                .family(family)
                .name("IT-Tip-vadel")
                .code("ITVADEL")
                .build());
        navrtka = attributeRepository.saveAndFlush(VariantAttribute.builder()
                .productType(type).name("Navrtka").build());
        prohrom = optionRepository.saveAndFlush(VariantAttributeOption.builder()
                .attribute(navrtka).value("Prohrom").build());
        optionRepository.saveAndFlush(VariantAttributeOption.builder()
                .attribute(navrtka).value("Al").build());

        Product product = fixture.product("IT-Proizvod-vadel");
        product.setProductType(type);
        return productRepository.saveAndFlush(product);
    }

    @Test
    @DisplayName("an unused attribute is deleted together with its values")
    void deletesUnused() {
        typedProduct();

        VariantAttributeDeletePreview preview = service.deletePreview(navrtka.getId());
        assertThat(preview.deletable()).isTrue();
        assertThat(preview.blockers()).isEmpty();
        assertThat(preview.options()).isEqualTo(2);

        service.delete(navrtka.getId());

        assertThat(attributeRepository.findById(navrtka.getId())).isEmpty();
        assertThat(optionRepository.findById(prohrom.getId())).isEmpty();
    }

    @Test
    @DisplayName("an attribute an operation is bound to is refused, naming the operation")
    void refusesWhenBoundToOperation() {
        PayrollScenarioFixture.Scenario scenario = fixture.scenario().build();
        Product product = typedProduct();
        Operation operation = fixture.operation(product, scenario.workCategory(), 40);
        operationService.setBinding(operation.getId(), List.of(prohrom.getId()));

        VariantAttributeDeletePreview preview = service.deletePreview(navrtka.getId());
        assertThat(preview.deletable()).isFalse();
        assertThat(preview.blockers()).anySatisfy(b ->
                assertThat(b).contains("operacije (1)").contains(operation.getOpName()));

        assertThatThrownBy(() -> service.delete(navrtka.getId()))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("Arhivirajte");
        assertThat(attributeRepository.findById(navrtka.getId())).isPresent();
    }

    @Test
    @DisplayName("an attribute a product variant picked is refused")
    void refusesWhenUsedByVariant() {
        Product product = typedProduct();
        ProductVariantCreateRequest request = new ProductVariantCreateRequest();
        request.setOptionIds(List.of(prohrom.getId()));
        variantService.create(product.getId(), request);

        VariantAttributeDeletePreview preview = service.deletePreview(navrtka.getId());
        assertThat(preview.deletable()).isFalse();
        assertThat(preview.blockers()).anySatisfy(b -> assertThat(b).contains("varijante proizvoda (1)"));

        assertThatThrownBy(() -> service.delete(navrtka.getId()))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    @DisplayName("an archived but unused attribute can still be deleted")
    void deletesArchivedUnused() {
        typedProduct();
        service.archive(navrtka.getId());

        service.delete(navrtka.getId());

        assertThat(attributeRepository.findById(navrtka.getId())).isEmpty();
    }

    // ── one value ────────────────────────────────────────────────────────────

    @Test
    @DisplayName("an unused value is deleted; its attribute and sibling stay")
    void deletesUnusedOption() {
        typedProduct();

        assertThat(service.optionDeletePreview(prohrom.getId()).deletable()).isTrue();
        service.deleteOption(prohrom.getId());

        assertThat(optionRepository.findById(prohrom.getId())).isEmpty();
        assertThat(attributeRepository.findById(navrtka.getId())).isPresent();
        assertThat(service.listOptions(navrtka.getId())).hasSize(1);
    }

    @Test
    @DisplayName("a value an operation is bound to is refused; the unbound sibling is not")
    void refusesBoundOption() {
        PayrollScenarioFixture.Scenario scenario = fixture.scenario().build();
        Product product = typedProduct();
        Operation operation = fixture.operation(product, scenario.workCategory(), 40);
        operationService.setBinding(operation.getId(), List.of(prohrom.getId()));

        assertThat(service.optionDeletePreview(prohrom.getId()).blockers())
                .anySatisfy(b -> assertThat(b).contains("operacije (1)"));
        assertThatThrownBy(() -> service.deleteOption(prohrom.getId()))
                .isInstanceOf(ConflictException.class);

        Long alId = service.listOptions(navrtka.getId()).stream()
                .filter(o -> o.getValue().equals("Al")).findFirst().orElseThrow().getId();
        assertThat(service.optionDeletePreview(alId).deletable()).isTrue();
    }

    @Test
    @DisplayName("a value a variant picked is refused")
    void refusesOptionUsedByVariant() {
        Product product = typedProduct();
        ProductVariantCreateRequest request = new ProductVariantCreateRequest();
        request.setOptionIds(List.of(prohrom.getId()));
        variantService.create(product.getId(), request);

        assertThat(service.optionDeletePreview(prohrom.getId()).blockers())
                .anySatisfy(b -> assertThat(b).contains("varijante proizvoda (1)"));
    }

    @Test
    @DisplayName("a value can be renamed, but not onto a live sibling")
    void renamesOption() {
        typedProduct();
        VariantAttributeOptionUpdateRequest rename = new VariantAttributeOptionUpdateRequest();
        rename.setValue("Prohrom A2");
        assertThat(service.updateOption(prohrom.getId(), rename).getValue()).isEqualTo("Prohrom A2");

        VariantAttributeOptionUpdateRequest clash = new VariantAttributeOptionUpdateRequest();
        clash.setValue("al");
        assertThatThrownBy(() -> service.updateOption(prohrom.getId(), clash))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    @DisplayName("restoring an archived value is refused while a live twin has the same value")
    void restoreRefusesLiveTwin() {
        typedProduct();
        service.archiveOption(prohrom.getId());
        VariantAttributeOptionCreateRequest twin = new VariantAttributeOptionCreateRequest();
        twin.setValue("Prohrom");
        service.createOption(navrtka.getId(), twin);

        assertThatThrownBy(() -> service.restoreOption(prohrom.getId()))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("već postoji");
    }
}
