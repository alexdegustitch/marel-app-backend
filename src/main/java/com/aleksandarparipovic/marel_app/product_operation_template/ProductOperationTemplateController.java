package com.aleksandarparipovic.marel_app.product_operation_template;

import com.aleksandarparipovic.marel_app.product_operation_template.dto.ProductOperationTemplateCreateRequest;
import com.aleksandarparipovic.marel_app.product_operation_template.dto.ProductOperationTemplateDto;
import com.aleksandarparipovic.marel_app.product_operation_template.dto.ProductOperationTemplateUpdateRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * A product's template operations. Listing and creation hang off the product; a
 * single template is addressed by its own id.
 *
 * <p>Reading is open to anybody signed in ({@code anyRequest().authenticated()}
 * in {@code SecurityConfig}); every write names OPERATION_MANAGE, the permission
 * the operations made from it need.
 */
@RestController
@RequiredArgsConstructor
public class ProductOperationTemplateController {

    private final ProductOperationTemplateService service;

    @GetMapping("/api/products/{productId}/operation-templates")
    public ResponseEntity<List<ProductOperationTemplateDto>> list(@PathVariable Long productId) {
        return ResponseEntity.ok(service.listForProduct(productId));
    }

    @PostMapping("/api/products/{productId}/operation-templates")
    @PreAuthorize("@perm.has('OPERATION_MANAGE')")
    public ResponseEntity<ProductOperationTemplateDto> create(
            @PathVariable Long productId,
            @Valid @RequestBody ProductOperationTemplateCreateRequest request
    ) {
        return ResponseEntity.ok(service.create(productId, request));
    }

    @PatchMapping("/api/product-operation-templates/{id}")
    @PreAuthorize("@perm.has('OPERATION_MANAGE')")
    public ResponseEntity<ProductOperationTemplateDto> update(
            @PathVariable Long id,
            @Valid @RequestBody ProductOperationTemplateUpdateRequest request
    ) {
        return ResponseEntity.ok(service.update(id, request));
    }

    /** Deactivate. Not a delete — products already copied from this template survive. */
    @DeleteMapping("/api/product-operation-templates/{id}")
    @PreAuthorize("@perm.has('OPERATION_MANAGE')")
    public ResponseEntity<Void> deactivate(@PathVariable Long id) {
        service.deactivate(id);
        return ResponseEntity.noContent().build();
    }

    /**
     * Trajno brisanje. Uvek dozvoljeno — proizvodi nose nezavisne kopije, pa
     * nijedan proizvod, nalog ni smena ne zavise od template reda.
     */
    @DeleteMapping("/api/product-operation-templates/{id}/permanent")
    @PreAuthorize("@perm.has('OPERATION_MANAGE')")
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/api/product-operation-templates/{id}/restore")
    @PreAuthorize("@perm.has('OPERATION_MANAGE')")
    public ResponseEntity<Void> restore(@PathVariable Long id) {
        service.restore(id);
        return ResponseEntity.noContent().build();
    }
}
