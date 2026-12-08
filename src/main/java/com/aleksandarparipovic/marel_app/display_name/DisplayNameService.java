package com.aleksandarparipovic.marel_app.display_name;

import com.aleksandarparipovic.marel_app.auth.CurrentUserService;
import com.aleksandarparipovic.marel_app.operation.OperationValueCodes;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Resolves the name the CURRENT VIEWER's role calls an entity, and manages the
 * overrides a role keeps for itself.
 *
 * <p>Resolution order is decided at the call sites (the mappers): role override
 * → the entity's own global override → the standard name. This service answers
 * only the first step, from a per-role in-memory map, so the hot paths (every
 * list and every dropdown) never pay a query for it. The whole table is at most
 * (products + operations) × roles rows; a role's map is loaded once and dropped
 * on its next write.
 *
 * <p>No authenticated viewer (background jobs, emails, exports) means NO
 * override, which is exactly the rule: documents that leave the application
 * keep standard names.
 */
@Service
@RequiredArgsConstructor
public class DisplayNameService {

    private final DisplayNameOverrideRepository repository;
    private final CurrentUserService currentUserService;
    private final OperationValueCodes operationValueCodes;

    /** role_name → (entity → the name that role sees). Invalidated per role on write. */
    private final ConcurrentHashMap<String, Map<EntityKey, String>> cache = new ConcurrentHashMap<>();

    private record EntityKey(DisplayNameEntityType type, long id) {
    }

    // ── Resolution (read path) ───────────────────────────────────────────────

    /** The override the current viewer's role keeps for this entity, if any. */
    public Optional<String> overrideForViewer(DisplayNameEntityType type, Long entityId) {
        if (entityId == null) {
            return Optional.empty();
        }
        String role = viewerRole();
        if (role == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(roleMap(role).get(new EntityKey(type, entityId)));
    }

    /**
     * The name the viewer sees for this product: the role's override when one is
     * kept, else exactly the value the call site already shows. For projection
     * rows: {@code row.withName(displayNames.productName(row.productId(), row.productName()))}.
     */
    public String productName(Long productId, String shownToday) {
        return overrideForViewer(DisplayNameEntityType.PRODUCT, productId).orElse(shownToday);
    }

    /**
     * The operation counterpart of {@link #productName(Long, String)} — plus the
     * codes of the attribute values the operation is bound to, for EVERY viewer
     * and on top of a role's override: „Livenje PAL (GEO)". A code the name
     * already carries is not repeated (see {@link OperationValueCodes}).
     */
    public String operationName(Long operationId, String shownToday) {
        String name = overrideForViewer(DisplayNameEntityType.OPERATION, operationId).orElse(shownToday);
        return operationValueCodes.decorate(operationId, name);
    }

    /**
     * The viewer's role for a query parameter: never null, '' outside an
     * authenticated request — the overrides table stores no '' role, so the
     * clause then matches nothing.
     */
    public String viewerRoleOrEmpty() {
        String role = viewerRole();
        return role == null ? "" : role;
    }

    private Map<EntityKey, String> roleMap(String roleName) {
        return cache.computeIfAbsent(roleName, role -> {
            Map<EntityKey, String> map = new HashMap<>();
            for (DisplayNameOverride o : repository.findAllByRoleName(role)) {
                map.put(new EntityKey(o.getEntityType(), o.getEntityId()), o.getDisplayName());
            }
            return Map.copyOf(map);
        });
    }

    /**
     * The viewer's role, lowercase-canonical, or null outside an authenticated
     * request. Each user holds exactly one role (CustomUserDetails grants one
     * authority), so the first ROLE_ authority is the role.
     */
    public String viewerRole() {
        return ViewerRoles.current();
    }

    // ── Administration (write path, always for the caller's own role) ───────

    /** The override the caller's role keeps for this entity, for the editor UI. */
    public Optional<String> ownOverride(DisplayNameEntityType type, Long entityId) {
        String role = requireViewerRole();
        return repository.findByEntityTypeAndEntityIdAndRoleName(type, entityId, role)
                .map(DisplayNameOverride::getDisplayName);
    }

    @Transactional
    public void upsertOwn(DisplayNameEntityType type, Long entityId, String displayName) {
        String role = requireViewerRole();
        String trimmed = displayName == null ? "" : displayName.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException("Prikazani naziv ne sme biti prazan.");
        }
        DisplayNameOverride override = repository
                .findByEntityTypeAndEntityIdAndRoleName(type, entityId, role)
                .orElseGet(() -> DisplayNameOverride.builder()
                        .entityType(type)
                        .entityId(entityId)
                        .roleName(role)
                        .createdBy(currentUserService.getCurrentUserId())
                        .build());
        override.setDisplayName(trimmed);
        override.setUpdatedBy(currentUserService.getCurrentUserId());
        repository.save(override);
        cache.remove(role);
    }

    @Transactional
    public void removeOwn(DisplayNameEntityType type, Long entityId) {
        String role = requireViewerRole();
        repository.findByEntityTypeAndEntityIdAndRoleName(type, entityId, role)
                .ifPresent(repository::delete);
        cache.remove(role);
    }

    /** Called by the deletion services when entities are hard-deleted. */
    @Transactional
    public void removeAllForEntities(DisplayNameEntityType type, List<Long> entityIds) {
        if (entityIds == null || entityIds.isEmpty()) {
            return;
        }
        repository.deleteAllForEntities(type, entityIds);
        cache.clear();
    }

    private String requireViewerRole() {
        String role = viewerRole();
        if (role == null) {
            throw new IllegalArgumentException("Uloga korisnika nije poznata.");
        }
        return role;
    }
}
