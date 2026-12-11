package com.aleksandarparipovic.marel_app.product_type;

import com.aleksandarparipovic.marel_app.common.ArchiveConfirmationRequest;
import com.aleksandarparipovic.marel_app.product_type.dto.ProductTypeArchivePreview;
import com.aleksandarparipovic.marel_app.product_type.dto.ProductTypeCreateRequest;
import com.aleksandarparipovic.marel_app.product_type.dto.ProductTypeDeletePreview;
import com.aleksandarparipovic.marel_app.product_type.dto.ProductTypeDto;
import com.aleksandarparipovic.marel_app.product_type.dto.ProductTypeOptionDto;
import com.aleksandarparipovic.marel_app.product_type.dto.ProductTypeUpdateRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * The middle level of the catalogue: types of product within a family.
 *
 * <p>Reading is open to anybody signed in ({@code anyRequest().authenticated()}
 * in {@code SecurityConfig}); every write names APP_SETTING_MANAGE here, the
 * capability that owns the šifarnici.
 */
@RestController
@RequestMapping("/api/product-types")
@RequiredArgsConstructor
public class ProductTypeController {

    private final ProductTypeService service;
    private final ProductTypeDeletionService deletionService;

    @PreAuthorize("@perm.has('APP_SETTING_MANAGE')")
    @PostMapping
    public ResponseEntity<ProductTypeDto> create(@Valid @RequestBody ProductTypeCreateRequest request) {
        return ResponseEntity.ok(service.create(request));
    }

    /**
     * One box searches name, code and description together. {@code familyId}
     * narrows the list to one family — see ProductTypeSpecifications.
     */
    @GetMapping
    public ResponseEntity<Page<ProductTypeDto>> search(
            @RequestParam(required = false) String query,
            @RequestParam(required = false) Long familyId,
            @RequestParam(required = false) Boolean active,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "25") int size,
            @RequestParam(defaultValue = "ASC") Sort.Direction direction,
            @RequestParam(defaultValue = "sortOrder") String sortBy
    ) {
        return ResponseEntity.ok(service.search(query, familyId, active, page, size, direction, sortBy));
    }

    /**
     * For pickers: the active types only. {@code familyId} narrows to the types
     * under one family — how the product form offers only the relevant types.
     */
    @GetMapping("/options")
    public ResponseEntity<List<ProductTypeOptionDto>> options(
            @RequestParam(required = false) Long familyId
    ) {
        return ResponseEntity.ok(service.options(familyId));
    }

    @GetMapping("/{id}")
    public ResponseEntity<ProductTypeDto> get(@PathVariable Long id) {
        return ResponseEntity.ok(service.get(id));
    }

    @PreAuthorize("@perm.has('APP_SETTING_MANAGE')")
    @PatchMapping("/{id}")
    public ResponseEntity<ProductTypeDto> update(
            @PathVariable Long id,
            @Valid @RequestBody ProductTypeUpdateRequest request
    ) {
        return ResponseEntity.ok(service.update(id, request));
    }

    /** What archiving would take along and what stands in its way. */
    @GetMapping("/{id}/archive-preview")
    public ResponseEntity<ProductTypeArchivePreview> archivePreview(@PathVariable Long id) {
        return ResponseEntity.ok(service.archivePreview(id));
    }

    /**
     * Archive, signed with the caller's password. The type's products go into
     * the archive with it, and restore undoes both.
     */
    @PreAuthorize("@perm.has('APP_SETTING_MANAGE')")
    @PostMapping("/{id}/archive")
    public ResponseEntity<Void> archive(
            @PathVariable Long id,
            @Valid @RequestBody ArchiveConfirmationRequest request,
            Authentication authentication
    ) {
        service.deactivate(id, request.getPassword(), authentication);
        return ResponseEntity.noContent().build();
    }

    @PreAuthorize("@perm.has('APP_SETTING_MANAGE')")
    @PutMapping("/{id}/restore")
    public ResponseEntity<Void> restore(@PathVariable Long id) {
        service.restore(id);
        return ResponseEntity.noContent().build();
    }

    /** Whether the type may be deleted, and what would go with it. */
    @GetMapping("/{id}/delete-blockers")
    public ResponseEntity<ProductTypeDeletePreview> getDeleteBlockers(@PathVariable Long id) {
        return ResponseEntity.ok(deletionService.preview(id));
    }

    /**
     * Delete a type nothing needs. {@code withProducts} is the caller's explicit
     * consent to delete its products as well — refused (409) without it when
     * there are any, and refused altogether when one of them was ever used.
     */
    @PreAuthorize("@perm.has('APP_SETTING_MANAGE') and (!#withProducts or @perm.has('PRODUCT_MANAGE'))")
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(
            @PathVariable Long id,
            @RequestParam(defaultValue = "false") boolean withProducts
    ) {
        deletionService.delete(id, withProducts);
        return ResponseEntity.noContent().build();
    }
}
