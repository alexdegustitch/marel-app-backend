package com.aleksandarparipovic.marel_app.archive_event;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * The archive history an object's page prints under its banner.
 *
 * <p>Read-only on purpose: events are written by the archive and restore
 * services, in the same transaction as the decision — never over HTTP.
 * Reading is open to everybody signed in, the same rule as the pages the
 * history appears on.
 */
@RestController
@RequestMapping("/api/archive-events")
@RequiredArgsConstructor
public class ArchiveEventController {

    private final ArchiveEventService archiveEventService;

    public record ArchiveEventDto(
            String action,
            OffsetDateTime occurredAt,
            Long actorId,
            String actorName,
            String reason
    ) {
    }

    /** e.g. {@code GET /api/archive-events/operation/42} — newest first. */
    @GetMapping("/{entityType}/{entityId}")
    public ResponseEntity<List<ArchiveEventDto>> history(
            @PathVariable String entityType,
            @PathVariable Long entityId
    ) {
        ArchiveEntityType type;
        try {
            type = ArchiveEntityType.fromPathSegment(entityType);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Nepoznat tip objekta: " + entityType);
        }

        return ResponseEntity.ok(archiveEventService.history(type, entityId).stream()
                .map(event -> new ArchiveEventDto(
                        event.getAction().name(),
                        event.getOccurredAt(),
                        event.getActor() == null ? null : event.getActor().getId(),
                        event.getActor() == null ? null : event.getActor().getFullName(),
                        event.getReason()))
                .toList());
    }
}
