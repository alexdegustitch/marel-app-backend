package com.aleksandarparipovic.marel_app;

import com.aleksandarparipovic.marel_app.operation.Operation;
import com.aleksandarparipovic.marel_app.operation.OperationService;
import com.aleksandarparipovic.marel_app.operation.dto.OperationBindingDto;
import com.aleksandarparipovic.marel_app.operation.dto.OperationDto;
import com.aleksandarparipovic.marel_app.operation.dto.OperationWithProductNameDto;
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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The multi-attribute binding: an operation may be bound to values of SEVERAL
 * attributes at once (AND across attributes), while each attribute still
 * carries at most ONE value — the schema's own rule (uq_ovo_operation_attr),
 * which the service used to narrow to one row altogether (SPEC odluka 4) and
 * no longer does.
 */
@Transactional
class OperationBindingIT extends AbstractIntegrationTest {

    @Autowired private OperationService operationService;
    @Autowired private OperationRepository operationRepository;
    @Autowired private ProductRepository productRepository;
    @Autowired private ProductTypeRepository typeRepository;
    @Autowired private ProductFamilyRepository familyRepository;
    @Autowired private VariantAttributeRepository attributeRepository;
    @Autowired private VariantAttributeOptionRepository optionRepository;
    @Autowired private PayrollScenarioFixture fixture;

    private ProductType type;
    private VariantAttributeOption prohrom;
    private VariantAttributeOption al;
    private VariantAttributeOption crvena;

    private Product typedProduct(PayrollScenarioFixture.Scenario scenario) {
        ProductFamily family = familyRepository.saveAndFlush(
                ProductFamily.builder().name("IT-Fam-binding-" + System.nanoTime()).build());
        type = typeRepository.saveAndFlush(ProductType.builder()
                .family(family)
                .name("IT-Tip-binding")
                .code("ITBIND")
                .build());

        VariantAttribute navrtka = attributeRepository.saveAndFlush(VariantAttribute.builder()
                .productType(type).name("Navrtka").build());
        VariantAttribute boja = attributeRepository.saveAndFlush(VariantAttribute.builder()
                .productType(type).name("Boja").build());
        prohrom = optionRepository.saveAndFlush(VariantAttributeOption.builder()
                .attribute(navrtka).value("Prohrom").build());
        al = optionRepository.saveAndFlush(VariantAttributeOption.builder()
                .attribute(navrtka).value("Al").build());
        crvena = optionRepository.saveAndFlush(VariantAttributeOption.builder()
                .attribute(boja).value("Crvena").build());

        Product product = fixture.product("IT-Proizvod-binding");
        product.setProductType(type);
        return productRepository.saveAndFlush(product);
    }

    @Test
    @DisplayName("an operation binds to values of two attributes at once, and reads back whole")
    void bindsAcrossAttributes() {
        PayrollScenarioFixture.Scenario scenario = fixture.scenario().build();
        Product product = typedProduct(scenario);
        Operation operation = fixture.operation(product, scenario.workCategory(), 40);

        operationService.setBinding(operation.getId(), List.of(prohrom.getId(), crvena.getId()));

        Operation reread = operationRepository.findById(operation.getId()).orElseThrow();
        assertThat(reread.getVariantBindings()).hasSize(2);

        // The detail read carries the whole list, sorted by attribute name,
        // and the legacy singular fields carry its first row.
        OperationWithProductNameDto dto = operationService.getOperation(operation.getId());
        assertThat(dto.getBindings())
                .extracting(OperationBindingDto::optionValue)
                .containsExactly("Crvena", "Prohrom");
        assertThat(dto.getBindingAttributeName()).isEqualTo("Boja");
        assertThat(dto.getBindingOptionValue()).isEqualTo("Crvena");
    }

    @Test
    @DisplayName("two values of the SAME attribute are refused, naming the attribute")
    void refusesTwoValuesOfOneAttribute() {
        PayrollScenarioFixture.Scenario scenario = fixture.scenario().build();
        Product product = typedProduct(scenario);
        Operation operation = fixture.operation(product, scenario.workCategory(), 40);

        assertThatThrownBy(() ->
                operationService.setBinding(operation.getId(), List.of(prohrom.getId(), al.getId())))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Navrtka");
    }

    @Test
    @DisplayName("the karton filter by one value keeps a multi-bound operation (anyMatch)")
    void attributeFilterMatchesAnyBoundValue() {
        PayrollScenarioFixture.Scenario scenario = fixture.scenario().build();
        Product product = typedProduct(scenario);
        Operation bound = fixture.operation(product, scenario.workCategory(), 40);
        Operation free = fixture.operation(product, scenario.workCategory(), 60);
        operationService.setBinding(bound.getId(), List.of(prohrom.getId(), crvena.getId()));

        // Filtered by one of its values: the bound operation is offered.
        List<OperationDto> byProhrom = operationService
                .getAllOperationsForProductDto(product.getId(), LocalDate.now(), null, prohrom.getId());
        assertThat(byProhrom).extracting(OperationDto::getId)
                .contains(bound.getId(), free.getId());

        // Filtered by a value it is NOT bound to: only the unbound one remains.
        List<OperationDto> byAl = operationService
                .getAllOperationsForProductDto(product.getId(), LocalDate.now(), null, al.getId());
        assertThat(byAl).extracting(OperationDto::getId)
                .contains(free.getId())
                .doesNotContain(bound.getId());
    }

    @Test
    @DisplayName("an empty list clears the binding")
    void emptyListClears() {
        PayrollScenarioFixture.Scenario scenario = fixture.scenario().build();
        Product product = typedProduct(scenario);
        Operation operation = fixture.operation(product, scenario.workCategory(), 40);

        operationService.setBinding(operation.getId(), List.of(prohrom.getId()));
        operationService.setBinding(operation.getId(), List.of());

        Operation reread = operationRepository.findById(operation.getId()).orElseThrow();
        assertThat(reread.getVariantBindings()).isEmpty();
        assertThat(operationService.getOperation(operation.getId()).getBindings()).isEmpty();
    }
}
