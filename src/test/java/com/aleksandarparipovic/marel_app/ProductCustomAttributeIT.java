package com.aleksandarparipovic.marel_app;

import com.aleksandarparipovic.marel_app.common.ConflictException;
import com.aleksandarparipovic.marel_app.product.Product;
import com.aleksandarparipovic.marel_app.product.repository.ProductRepository;
import com.aleksandarparipovic.marel_app.product_custom_attribute.ProductCustomAttributeService;
import com.aleksandarparipovic.marel_app.product_custom_attribute.dto.ProductCustomAttributeDtos.ProductCustomAttributeCreateRequest;
import com.aleksandarparipovic.marel_app.product_custom_attribute.dto.ProductCustomAttributeDtos.ProductCustomAttributeDto;
import com.aleksandarparipovic.marel_app.product_custom_attribute.dto.ProductCustomAttributeDtos.ProductCustomAttributeUpdateRequest;
import com.aleksandarparipovic.marel_app.product_family.ProductFamily;
import com.aleksandarparipovic.marel_app.product_family.ProductFamilyRepository;
import com.aleksandarparipovic.marel_app.product_type.ProductType;
import com.aleksandarparipovic.marel_app.product_type.ProductTypeRepository;
import com.aleksandarparipovic.marel_app.product_type_attribute.ProductTypeAttribute;
import com.aleksandarparipovic.marel_app.product_type_attribute.ProductTypeAttributeRepository;
import com.aleksandarparipovic.marel_app.support.AbstractIntegrationTest;
import com.aleksandarparipovic.marel_app.support.PayrollScenarioFixture;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * A product's own spec lines (V94): free name + optional unit and value,
 * deleted outright when wrong. One label once per sheet — against the
 * product's other custom lines AND the type's active attributes.
 */
@Transactional
class ProductCustomAttributeIT extends AbstractIntegrationTest {

    @Autowired private ProductCustomAttributeService service;
    @Autowired private PayrollScenarioFixture fixture;
    @Autowired private ProductRepository productRepository;
    @Autowired private ProductTypeRepository typeRepository;
    @Autowired private ProductFamilyRepository familyRepository;
    @Autowired private ProductTypeAttributeRepository typeAttributeRepository;

    private static ProductCustomAttributeCreateRequest create(String name, String unit, String value) {
        ProductCustomAttributeCreateRequest request = new ProductCustomAttributeCreateRequest();
        request.setName(name);
        request.setUnit(unit);
        request.setValue(value);
        return request;
    }

    @Test
    @DisplayName("a line is created, edited field by field, listed in order, and deleted outright")
    void roundTrip() {
        Product product = fixture.product("IT-Proizvod-custom-" + System.nanoTime());

        ProductCustomAttributeDto masa = service.create(product.getId(), create("Masa", "g", "120"));
        service.create(product.getId(), create("Sertifikat", null, null));

        List<ProductCustomAttributeDto> listed = service.listForProduct(product.getId());
        assertThat(listed).extracting(ProductCustomAttributeDto::name)
                .containsExactly("Masa", "Sertifikat");
        assertThat(listed.get(1).value()).isNull();

        // Null leaves a field; a blank clears it.
        ProductCustomAttributeUpdateRequest update = new ProductCustomAttributeUpdateRequest();
        update.setValue("135");
        assertThat(service.update(masa.id(), update).value()).isEqualTo("135");
        ProductCustomAttributeUpdateRequest clear = new ProductCustomAttributeUpdateRequest();
        clear.setUnit("  ");
        ProductCustomAttributeDto cleared = service.update(masa.id(), clear);
        assertThat(cleared.unit()).isNull();
        assertThat(cleared.value()).isEqualTo("135");

        service.delete(masa.id());
        assertThat(service.listForProduct(product.getId()))
                .extracting(ProductCustomAttributeDto::name)
                .containsExactly("Sertifikat");
    }

    @Test
    @DisplayName("the same label twice is refused: another custom line, or the type's own attribute")
    void oneLabelOncePerSheet() {
        ProductFamily family = familyRepository.saveAndFlush(
                ProductFamily.builder().name("IT-Fam-custom-" + System.nanoTime()).build());
        ProductType type = typeRepository.saveAndFlush(ProductType.builder()
                .family(family)
                .name("IT-Tip-custom-" + System.nanoTime())
                .code("ITCA" + System.nanoTime())
                .build());
        typeAttributeRepository.saveAndFlush(ProductTypeAttribute.builder()
                .productType(type).name("Presek")
                .dataType(com.aleksandarparipovic.marel_app.product_type_attribute.AttributeDataType.NUMBER)
                .sortOrder(0).required(false).isActive(true)
                .build());

        Product product = fixture.product("IT-Proizvod-custom2-" + System.nanoTime());
        product.setProductType(type);
        productRepository.saveAndFlush(product);

        service.create(product.getId(), create("Masa", "g", null));

        assertThatThrownBy(() -> service.create(product.getId(), create("  masa ", null, null)))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("već ima atribut");

        assertThatThrownBy(() -> service.create(product.getId(), create("presek", null, null)))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("već definiše");
    }
}
