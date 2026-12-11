package com.aleksandarparipovic.marel_app.product_family;

import com.aleksandarparipovic.marel_app.common.ArchiveConfirmationRequest;
import com.aleksandarparipovic.marel_app.product_family.dto.ProductFamilyArchivePreview;
import com.aleksandarparipovic.marel_app.product_family.dto.ProductFamilyCreateRequest;
import com.aleksandarparipovic.marel_app.product_family.dto.ProductFamilyDeletePreview;
import com.aleksandarparipovic.marel_app.product_family.dto.ProductFamilyDto;
import com.aleksandarparipovic.marel_app.product_family.dto.ProductFamilyOptionDto;
import com.aleksandarparipovic.marel_app.product_family.dto.ProductFamilyUpdateRequest;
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
 * The top level of the catalogue: families of products.
 *
 * <p>Reading is open to anybody signed in ({@code anyRequest().authenticated()}
 * in {@code SecurityConfig}); every write names APP_SETTING_MANAGE here, the
 * capability that owns the šifarnici.
 */
@RestController
@RequestMapping("/api/product-families")
@RequiredArgsConstructor
public class ProductFamilyController {

    private final ProductFamilyService service;
    private final ProductFamilyDeletionService deletionService;

    @PostMapping
    @PreAuthorize("@perm.has('APP_SETTING_MANAGE')")
    public ResponseEntity<ProductFamilyDto> create(@Valid @RequestBody ProductFamilyCreateRequest request) {
        return ResponseEntity.ok(service.create(request));
    }

    /** One box searches name and description together — see ProductFamilySpecifications. */
    @GetMapping
    public ResponseEntity<Page<ProductFamilyDto>> search(
            @RequestParam(required = false) String query,
            @RequestParam(required = false) Boolean active,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "25") int size,
            @RequestParam(defaultValue = "ASC") Sort.Direction direction,
            @RequestParam(defaultValue = "sortOrder") String sortBy
    ) {
        return ResponseEntity.ok(service.search(query, active, page, size, direction, sortBy));
    }

    /** For pickers: the active families only, in list order. */
    @GetMapping("/options")
    public ResponseEntity<List<ProductFamilyOptionDto>> options() {
        return ResponseEntity.ok(service.options());
    }

    @GetMapping("/{id}")
    public ResponseEntity<ProductFamilyDto> get(@PathVariable Long id) {
        return ResponseEntity.ok(service.get(id));
    }

    @PatchMapping("/{id}")
    @PreAuthorize("@perm.has('APP_SETTING_MANAGE')")
    public ResponseEntity<ProductFamilyDto> update(
            @PathVariable Long id,
            @Valid @RequestBody ProductFamilyUpdateRequest request
    ) {
        return ResponseEntity.ok(service.update(id, request));
    }

    /** What archiving would take along (types, products) and what stands in its way. */
    @GetMapping("/{id}/archive-preview")
    public ResponseEntity<ProductFamilyArchivePreview> archivePreview(@PathVariable Long id) {
        return ResponseEntity.ok(service.archivePreview(id));
    }

    /**
     * Archive, signed with the caller's password. The family's types and their
     * products go into the archive with it, and restore undoes all of it.
     */
    @PostMapping("/{id}/archive")
    @PreAuthorize("@perm.has('APP_SETTING_MANAGE')")
    public ResponseEntity<Void> archive(
            @PathVariable Long id,
            @Valid @RequestBody ArchiveConfirmationRequest request,
            Authentication authentication
    ) {
        service.deactivate(id, request.getPassword(), authentication);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/{id}/restore")
    @PreAuthorize("@perm.has('APP_SETTING_MANAGE')")
    public ResponseEntity<Void> restore(@PathVariable Long id) {
        service.restore(id);
        return ResponseEntity.noContent().build();
    }

    /** Whether the family may be deleted, and what would go with it. */
    @GetMapping("/{id}/delete-blockers")
    public ResponseEntity<ProductFamilyDeletePreview> getDeleteBlockers(@PathVariable Long id) {
        return ResponseEntity.ok(deletionService.preview(id));
    }

    /**
     * Delete a family nothing needs. {@code withContents} is the caller's
     * explicit consent to delete its types and their products as well.
     */
    @DeleteMapping("/{id}")
    @PreAuthorize("@perm.has('APP_SETTING_MANAGE') and (!#withContents or @perm.has('PRODUCT_MANAGE'))")
    public ResponseEntity<Void> delete(
            @PathVariable Long id,
            @RequestParam(defaultValue = "false") boolean withContents
    ) {
        deletionService.delete(id, withContents);
        return ResponseEntity.noContent().build();
    }
}
