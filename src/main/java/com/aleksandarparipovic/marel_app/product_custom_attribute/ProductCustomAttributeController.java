package com.aleksandarparipovic.marel_app.product_custom_attribute;

import com.aleksandarparipovic.marel_app.product_custom_attribute.dto.ProductCustomAttributeDtos.ProductCustomAttributeCreateRequest;
import com.aleksandarparipovic.marel_app.product_custom_attribute.dto.ProductCustomAttributeDtos.ProductCustomAttributeDto;
import com.aleksandarparipovic.marel_app.product_custom_attribute.dto.ProductCustomAttributeDtos.ProductCustomAttributeUpdateRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * A product's own spec lines. Listing and creation hang off the product
 * ({@code /api/products/{productId}/custom-attributes}); updating and deleting
 * a single line address it by its own id. Writing is gated by PRODUCT_MANAGE in
 * {@code SecurityConfig}, the same as the rest of the product's data.
 */
@RestController
@RequiredArgsConstructor
public class ProductCustomAttributeController {

    private final ProductCustomAttributeService service;

    @GetMapping("/api/products/{productId}/custom-attributes")
    public ResponseEntity<List<ProductCustomAttributeDto>> list(@PathVariable Long productId) {
        return ResponseEntity.ok(service.listForProduct(productId));
    }

    @PostMapping("/api/products/{productId}/custom-attributes")
    public ResponseEntity<ProductCustomAttributeDto> create(
            @PathVariable Long productId,
            @Valid @RequestBody ProductCustomAttributeCreateRequest request
    ) {
        return ResponseEntity.ok(service.create(productId, request));
    }

    @PatchMapping("/api/product-custom-attributes/{id}")
    public ResponseEntity<ProductCustomAttributeDto> update(
            @PathVariable Long id,
            @Valid @RequestBody ProductCustomAttributeUpdateRequest request
    ) {
        return ResponseEntity.ok(service.update(id, request));
    }

    /** A hard delete on purpose: the audit log keeps the history. */
    @DeleteMapping("/api/product-custom-attributes/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return ResponseEntity.noContent().build();
    }
}
