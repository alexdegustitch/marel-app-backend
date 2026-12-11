package com.aleksandarparipovic.marel_app.product_type_operation;

import com.aleksandarparipovic.marel_app.product_type_operation.dto.ProductTypeOperationCreateRequest;
import com.aleksandarparipovic.marel_app.product_type_operation.dto.ProductTypeOperationDto;
import com.aleksandarparipovic.marel_app.product_type_operation.dto.ProductTypeOperationUpdateRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * A product type's operation TEMPLATE. Listing and creation hang off the type
 * ({@code /api/product-types/{typeId}/operations}); updating and deactivating a
 * single template operation address it directly by its own id — the same shape
 * as {@code ProductTypeAttributeController}.
 *
 * <p>Reading is open to anybody signed in ({@code anyRequest().authenticated()}
 * in {@code SecurityConfig}); every write names APP_SETTING_MANAGE here, like the
 * attributes. Copying a template onto a product is a different act: it lives under
 * {@code /api/operations/**} and stays gated by {@code OPERATION_MANAGE}.
 */
@RestController
@RequiredArgsConstructor
public class ProductTypeOperationController {

    private final ProductTypeOperationService service;

    @GetMapping("/api/product-types/{typeId}/operations")
    public ResponseEntity<List<ProductTypeOperationDto>> list(@PathVariable Long typeId) {
        return ResponseEntity.ok(service.listForType(typeId));
    }

    @PostMapping("/api/product-types/{typeId}/operations")
    @PreAuthorize("@perm.has('APP_SETTING_MANAGE')")
    public ResponseEntity<ProductTypeOperationDto> create(
            @PathVariable Long typeId,
            @Valid @RequestBody ProductTypeOperationCreateRequest request
    ) {
        return ResponseEntity.ok(service.create(typeId, request));
    }

    @PatchMapping("/api/product-type-operations/{id}")
    @PreAuthorize("@perm.has('APP_SETTING_MANAGE')")
    public ResponseEntity<ProductTypeOperationDto> update(
            @PathVariable Long id,
            @Valid @RequestBody ProductTypeOperationUpdateRequest request
    ) {
        return ResponseEntity.ok(service.update(id, request));
    }

    /** Deactivate. Not a delete — products already copied from this template survive. */
    @DeleteMapping("/api/product-type-operations/{id}")
    @PreAuthorize("@perm.has('APP_SETTING_MANAGE')")
    public ResponseEntity<Void> deactivate(@PathVariable Long id) {
        service.deactivate(id);
        return ResponseEntity.noContent().build();
    }

    /**
     * Trajno brisanje. Uvek dozvoljeno — proizvodi nose nezavisne kopije, pa
     * nijedan proizvod, nalog ni smena ne zavise od template reda.
     */
    @DeleteMapping("/api/product-type-operations/{id}/permanent")
    @PreAuthorize("@perm.has('APP_SETTING_MANAGE')")
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/api/product-type-operations/{id}/restore")
    @PreAuthorize("@perm.has('APP_SETTING_MANAGE')")
    public ResponseEntity<Void> restore(@PathVariable Long id) {
        service.restore(id);
        return ResponseEntity.noContent().build();
    }
}
