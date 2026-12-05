package com.aleksandarparipovic.marel_app.display_name;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * A role's own display names. Every role may keep its own — that is the whole
 * point: the override is how THAT role sees the entity on its own pages — so
 * there is no permission gate beyond being signed in, and every endpoint works
 * on the CALLER's role only.
 */
@RestController
@RequestMapping("/api/display-names")
@RequiredArgsConstructor
public class DisplayNameOverrideController {

    private final DisplayNameService service;

    public record OverrideDto(String displayName) {
    }

    public record SetRequest(
            @NotBlank(message = "Prikazani naziv ne sme biti prazan.")
            @Size(max = 255, message = "Prikazani naziv može imati najviše 255 znakova.")
            String displayName) {
    }

    @GetMapping("/{entityType}/{entityId}")
    public ResponseEntity<OverrideDto> get(@PathVariable String entityType, @PathVariable Long entityId) {
        DisplayNameEntityType type = DisplayNameEntityType.fromPath(entityType);
        return ResponseEntity.ok(new OverrideDto(service.ownOverride(type, entityId).orElse(null)));
    }

    @PutMapping("/{entityType}/{entityId}")
    public ResponseEntity<OverrideDto> set(@PathVariable String entityType,
                                           @PathVariable Long entityId,
                                           @Valid @RequestBody SetRequest request) {
        DisplayNameEntityType type = DisplayNameEntityType.fromPath(entityType);
        service.upsertOwn(type, entityId, request.displayName());
        return ResponseEntity.ok(new OverrideDto(service.ownOverride(type, entityId).orElse(null)));
    }

    @DeleteMapping("/{entityType}/{entityId}")
    public ResponseEntity<Void> remove(@PathVariable String entityType, @PathVariable Long entityId) {
        DisplayNameEntityType type = DisplayNameEntityType.fromPath(entityType);
        service.removeOwn(type, entityId);
        return ResponseEntity.noContent().build();
    }
}
