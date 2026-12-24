package com.aleksandarparipovic.marel_app.product_substitute;

import com.aleksandarparipovic.marel_app.product_substitute.dto.ProductSubstituteDtos.*;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * The substitute products of a product (V88). Listing and creation hang off
 * the product (so the catalogue's read-open / PRODUCT_MANAGE-write split
 * applies by URL); a single substitute is addressed by its own id under
 * {@code /api/product-substitutes}, which {@code SecurityConfig} gates the
 * same way — the V76 variants layout.
 */
@RestController
@RequiredArgsConstructor
public class ProductSubstituteController {

    private final ProductSubstituteService service;
    private final ProductToSubstituteService toSubstitute;

    @GetMapping("/api/products/{productId}/substitutes")
    public ResponseEntity<List<ProductSubstituteDto>> list(
            @PathVariable Long productId,
            @RequestParam(name = "active", required = false, defaultValue = "false") boolean onlyActive
    ) {
        return ResponseEntity.ok(service.listForProduct(productId, onlyActive));
    }

    @PostMapping("/api/products/{productId}/substitutes")
    public ResponseEntity<ProductSubstituteDto> create(
            @PathVariable Long productId,
            @Valid @RequestBody ProductSubstituteCreateRequest request
    ) {
        return ResponseEntity.ok(service.create(productId, request));
    }

    /** A product entered by mistake becomes a substitute of another; refused (409) once it was used. */
    @PostMapping("/api/products/{productId}/convert-to-substitute")
    public ResponseEntity<ProductSubstituteDto> convert(
            @PathVariable Long productId,
            @Valid @RequestBody ProductToSubstituteRequest request
    ) {
        return ResponseEntity.ok(toSubstitute.convert(productId, request));
    }

    @PatchMapping("/api/product-substitutes/{id}")
    public ResponseEntity<ProductSubstituteDto> update(
            @PathVariable Long id,
            @Valid @RequestBody ProductSubstituteUpdateRequest request
    ) {
        return ResponseEntity.ok(service.update(id, request));
    }

    /** Archive, not delete — lines that ordered under this code keep pointing at it. */
    @DeleteMapping("/api/product-substitutes/{id}")
    public ResponseEntity<Void> archive(@PathVariable Long id) {
        service.archive(id);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/api/product-substitutes/{id}/restore")
    public ResponseEntity<Void> restore(@PathVariable Long id) {
        service.restore(id);
        return ResponseEntity.noContent().build();
    }
}
