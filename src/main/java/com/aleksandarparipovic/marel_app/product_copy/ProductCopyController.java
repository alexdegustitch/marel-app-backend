package com.aleksandarparipovic.marel_app.product_copy;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Taking over from another product. {@code SecurityConfig} asks PRODUCT_MANAGE of
 * everything written under {@code /api/products/**}; operations are a right of their own.
 */
@RestController
@RequestMapping("/api/products/{productId}/copy-from")
@RequiredArgsConstructor
public class ProductCopyController {

    private final ProductCopyService service;

    /** The same copy, undone: what would be added and what skipped. */
    @PostMapping("/preview")
    @PreAuthorize("!(#request.operations or #request.operationTemplates) or @perm.has('OPERATION_MANAGE')")
    public ResponseEntity<ProductCopyResult> preview(
            @PathVariable Long productId,
            @Valid @RequestBody ProductCopyRequest request
    ) {
        return ResponseEntity.ok(service.preview(productId, request));
    }

    @PostMapping
    @PreAuthorize("!(#request.operations or #request.operationTemplates) or @perm.has('OPERATION_MANAGE')")
    public ResponseEntity<ProductCopyResult> copy(
            @PathVariable Long productId,
            @Valid @RequestBody ProductCopyRequest request
    ) {
        return ResponseEntity.ok(service.copy(productId, request));
    }
}
