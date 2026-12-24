package com.aleksandarparipovic.marel_app.product_custom_attribute;

import com.aleksandarparipovic.marel_app.common.ConflictException;
import com.aleksandarparipovic.marel_app.product.Product;
import com.aleksandarparipovic.marel_app.product.repository.ProductRepository;
import com.aleksandarparipovic.marel_app.product_custom_attribute.dto.ProductCustomAttributeDtos.ProductCustomAttributeCreateRequest;
import com.aleksandarparipovic.marel_app.product_custom_attribute.dto.ProductCustomAttributeDtos.ProductCustomAttributeDto;
import com.aleksandarparipovic.marel_app.product_custom_attribute.dto.ProductCustomAttributeDtos.ProductCustomAttributeUpdateRequest;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * A product's technical data — since V114 its only list of them.
 *
 * <p><b>The rule this service holds:</b> one label appears ONCE on the spec
 * sheet; the unique index in the database says the same.
 */
@Service
@RequiredArgsConstructor
public class ProductCustomAttributeService {

    private final ProductCustomAttributeRepository repository;
    private final ProductRepository productRepository;

    @Transactional(readOnly = true)
    public List<ProductCustomAttributeDto> listForProduct(Long productId) {
        requireProduct(productId);
        return repository.findByProduct_IdOrderBySortOrderAscNameAsc(productId)
                .stream()
                .map(ProductCustomAttributeService::toDto)
                .toList();
    }

    @Transactional
    public ProductCustomAttributeDto create(Long productId, ProductCustomAttributeCreateRequest request) {
        Product product = requireProduct(productId);
        String name = request.getName().trim();
        requireFreeName(product, name, null);

        ProductCustomAttribute saved = repository.save(ProductCustomAttribute.builder()
                .product(product)
                .name(name)
                .unit(blankToNull(request.getUnit()))
                .value(blankToNull(request.getValue()))
                .sortOrder(request.getSortOrder() == null ? 0 : request.getSortOrder())
                .build());
        return toDto(saved);
    }

    @Transactional
    public ProductCustomAttributeDto update(Long id, ProductCustomAttributeUpdateRequest request) {
        ProductCustomAttribute attribute = repository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Atribut nije pronađen: " + id));

        if (request.getName() != null) {
            String name = request.getName().trim();
            if (name.isEmpty()) {
                throw new IllegalArgumentException("Naziv atributa je obavezan.");
            }
            if (!name.equalsIgnoreCase(attribute.getName())) {
                requireFreeName(attribute.getProduct(), name, attribute.getId());
            }
            attribute.setName(name);
        }
        // Null leaves the field; a blank clears it — the sheet then draws "—".
        if (request.getUnit() != null) {
            attribute.setUnit(blankToNull(request.getUnit()));
        }
        if (request.getValue() != null) {
            attribute.setValue(blankToNull(request.getValue()));
        }
        if (request.getSortOrder() != null) {
            attribute.setSortOrder(request.getSortOrder());
        }
        return toDto(repository.save(attribute));
    }

    @Transactional
    public void delete(Long id) {
        ProductCustomAttribute attribute = repository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Atribut nije pronađen: " + id));
        repository.delete(attribute);
    }

    /** One label once: among the product's own lines. */
    private void requireFreeName(Product product, String name, Long selfId) {
        boolean takenByCustom = repository.findByProduct_IdOrderBySortOrderAscNameAsc(product.getId())
                .stream()
                .anyMatch(row -> !row.getId().equals(selfId) && row.getName().equalsIgnoreCase(name));
        if (takenByCustom) {
            throw new ConflictException("Proizvod već ima atribut sa ovim nazivom.");
        }
    }

    private Product requireProduct(Long productId) {
        return productRepository.findById(productId)
                .orElseThrow(() -> new EntityNotFoundException("Proizvod nije pronađen: " + productId));
    }

    private static ProductCustomAttributeDto toDto(ProductCustomAttribute attribute) {
        return new ProductCustomAttributeDto(
                attribute.getId(),
                attribute.getProduct().getId(),
                attribute.getName(),
                attribute.getUnit(),
                attribute.getValue(),
                attribute.getSortOrder());
    }

    private static String blankToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
