package com.aleksandarparipovic.marel_app.auto_operation;

import com.aleksandarparipovic.marel_app.auto_operation.dto.AutoOperationAdminDto;
import com.aleksandarparipovic.marel_app.auto_operation.dto.UpsertAutoOperationRequest;
import com.aleksandarparipovic.marel_app.common.ArchiveConfirmationRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * The automatic-operations šifarnik (defaults only — assignments live under
 * /api/employees/{id}/auto-operations). Everything here is APP_SETTING_MANAGE,
 * the capability that owns the šifarnici screen, and SecurityConfig matches
 * the same URLs, belt and braces.
 */
@RestController
@RequestMapping("/api/auto-operations")
@RequiredArgsConstructor
public class AutoOperationAdminController {

    private final AutoOperationAdminService service;

    @GetMapping("/admin")
    @PreAuthorize("@perm.has('APP_SETTING_MANAGE')")
    public ResponseEntity<List<AutoOperationAdminDto>> listAll() {
        return ResponseEntity.ok(service.listAll());
    }

    @PostMapping
    @PreAuthorize("@perm.has('APP_SETTING_MANAGE')")
    public ResponseEntity<AutoOperationAdminDto> create(@Valid @RequestBody UpsertAutoOperationRequest request) {
        return ResponseEntity.ok(service.create(request));
    }

    @PatchMapping("/{id}")
    @PreAuthorize("@perm.has('APP_SETTING_MANAGE')")
    public ResponseEntity<AutoOperationAdminDto> update(
            @PathVariable Long id,
            @Valid @RequestBody UpsertAutoOperationRequest request
    ) {
        return ResponseEntity.ok(service.update(id, request));
    }

    /** Archive, signed with the caller's password; restore undoes it. */
    @PostMapping("/{id}/archive")
    @PreAuthorize("@perm.has('APP_SETTING_MANAGE')")
    public ResponseEntity<Void> archive(
            @PathVariable Long id,
            @Valid @RequestBody ArchiveConfirmationRequest request,
            Authentication authentication
    ) {
        service.archive(id, request.getPassword(), authentication);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/{id}/restore")
    @PreAuthorize("@perm.has('APP_SETTING_MANAGE')")
    public ResponseEntity<Void> restore(@PathVariable Long id) {
        service.restore(id);
        return ResponseEntity.noContent().build();
    }
}
