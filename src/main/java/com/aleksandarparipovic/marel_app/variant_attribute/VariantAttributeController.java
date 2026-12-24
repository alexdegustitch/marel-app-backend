package com.aleksandarparipovic.marel_app.variant_attribute;

import com.aleksandarparipovic.marel_app.common.ConflictException;
import com.aleksandarparipovic.marel_app.product_type.RetiredTypeWrites;
import com.aleksandarparipovic.marel_app.variant_attribute.dto.VariantAttributeDtos.*;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * What a product varies by. Listing and creation hang off the product;
 * a single attribute or option is addressed by its own id.
 *
 * <p>Reading is open to anybody signed in ({@code anyRequest().authenticated()}
 * in {@code SecurityConfig}); every write names PRODUCT_MANAGE here, like
 * the rest of the product's data.
 */
@RestController
@RequiredArgsConstructor
public class VariantAttributeController {

    private final VariantAttributeService service;

    // ── attributes of a product ────────────────────────────────────────────────

    @GetMapping("/api/products/{productId}/variant-attributes")
    public ResponseEntity<List<VariantAttributeDto>> list(@PathVariable Long productId) {
        return ResponseEntity.ok(service.listForProduct(productId));
    }

    /** The old address, answered while tabs loaded before V114 may still be open. */
    @GetMapping("/api/product-types/{typeId}/variant-attributes")
    public ResponseEntity<List<VariantAttributeDto>> listFromRetiredType(@PathVariable Long typeId) {
        return ResponseEntity.ok(service.listFromRetiredType(typeId));
    }

    /** Mapped only so that a write from such a tab gets RetiredTypeWrites' answer, not a bare 405. */
    @PostMapping("/api/product-types/{typeId}/variant-attributes")
    public void createOnRetiredType(@PathVariable Long typeId) {
        throw new ConflictException(RetiredTypeWrites.MESSAGE);
    }

    @PostMapping("/api/products/{productId}/variant-attributes")
    @PreAuthorize("@perm.has('PRODUCT_MANAGE')")
    public ResponseEntity<VariantAttributeDto> create(
            @PathVariable Long productId,
            @Valid @RequestBody VariantAttributeCreateRequest request
    ) {
        return ResponseEntity.ok(service.create(productId, request));
    }

    @PatchMapping("/api/variant-attributes/{id}")
    @PreAuthorize("@perm.has('PRODUCT_MANAGE')")
    public ResponseEntity<VariantAttributeDto> update(
            @PathVariable Long id,
            @Valid @RequestBody VariantAttributeUpdateRequest request
    ) {
        return ResponseEntity.ok(service.update(id, request));
    }

    /** Archive, not delete — variants and bindings that reference it stay valid. */
    @DeleteMapping("/api/variant-attributes/{id}")
    @PreAuthorize("@perm.has('PRODUCT_MANAGE')")
    public ResponseEntity<Void> archive(@PathVariable Long id) {
        service.archive(id);
        return ResponseEntity.noContent().build();
    }

    /** What stands in the way of deleting it outright — the screen explains instead of refusing after the click. */
    @GetMapping("/api/variant-attributes/{id}/delete-blockers")
    public ResponseEntity<VariantAttributeDeletePreview> deleteBlockers(@PathVariable Long id) {
        return ResponseEntity.ok(service.deletePreview(id));
    }

    /**
     * Delete, not archive — only an attribute no operation and no variant ever
     * used. A separate path because plain DELETE has always meant "archive".
     */
    @DeleteMapping("/api/variant-attributes/{id}/permanent")
    @PreAuthorize("@perm.has('PRODUCT_MANAGE')")
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/api/variant-attributes/{id}/restore")
    @PreAuthorize("@perm.has('PRODUCT_MANAGE')")
    public ResponseEntity<Void> restore(@PathVariable Long id) {
        service.restore(id);
        return ResponseEntity.noContent().build();
    }

    // ── options of an attribute ─────────────────────────────────────────────

    @GetMapping("/api/variant-attributes/{id}/options")
    public ResponseEntity<List<VariantAttributeOptionDto>> listOptions(@PathVariable Long id) {
        return ResponseEntity.ok(service.listOptions(id));
    }

    @PostMapping("/api/variant-attributes/{id}/options")
    @PreAuthorize("@perm.has('PRODUCT_MANAGE')")
    public ResponseEntity<VariantAttributeOptionDto> createOption(
            @PathVariable Long id,
            @Valid @RequestBody VariantAttributeOptionCreateRequest request
    ) {
        return ResponseEntity.ok(service.createOption(id, request));
    }

    @PatchMapping("/api/variant-attribute-options/{id}")
    @PreAuthorize("@perm.has('PRODUCT_MANAGE')")
    public ResponseEntity<VariantAttributeOptionDto> updateOption(
            @PathVariable Long id,
            @Valid @RequestBody VariantAttributeOptionUpdateRequest request
    ) {
        return ResponseEntity.ok(service.updateOption(id, request));
    }

    @DeleteMapping("/api/variant-attribute-options/{id}")
    @PreAuthorize("@perm.has('PRODUCT_MANAGE')")
    public ResponseEntity<Void> archiveOption(@PathVariable Long id) {
        service.archiveOption(id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/api/variant-attribute-options/{id}/delete-blockers")
    public ResponseEntity<VariantAttributeOptionDeletePreview> optionDeleteBlockers(@PathVariable Long id) {
        return ResponseEntity.ok(service.optionDeletePreview(id));
    }

    /** Delete, not archive — only a value no operation and no variant ever used. */
    @DeleteMapping("/api/variant-attribute-options/{id}/permanent")
    @PreAuthorize("@perm.has('PRODUCT_MANAGE')")
    public ResponseEntity<Void> deleteOption(@PathVariable Long id) {
        service.deleteOption(id);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/api/variant-attribute-options/{id}/restore")
    @PreAuthorize("@perm.has('PRODUCT_MANAGE')")
    public ResponseEntity<Void> restoreOption(@PathVariable Long id) {
        service.restoreOption(id);
        return ResponseEntity.noContent().build();
    }
}
