package com.aleksandarparipovic.marel_app.archive_event;

import com.aleksandarparipovic.marel_app.auth.CurrentUserService;
import com.aleksandarparipovic.marel_app.user.User;
import com.aleksandarparipovic.marel_app.user.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;

/**
 * Writes and reads the archive/restore decision log (V79).
 *
 * <p>{@code record} runs in the CALLER's transaction on purpose: the event is
 * part of the decision, so an archive that rolls back must take its event down
 * with it — a log that says something happened when it did not is worse than
 * no log.
 */
@Service
@RequiredArgsConstructor
public class ArchiveEventService {

    private final ArchiveEventRepository repository;
    private final UserRepository userRepository;
    private final CurrentUserService currentUserService;

    /**
     * One decision, written beside the change it describes.
     *
     * <p>The actor is whoever is signed in; a path with no authentication (a
     * system job) records the decision with no actor rather than failing it —
     * the same NULL-safety the audit triggers keep for recalc writes.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void record(ArchiveEntityType entityType, Long entityId,
                       ArchiveEvent.Action action, String reason) {
        User actor = null;
        Long actorId = currentUserService.getCurrentUserId();
        if (actorId != null) {
            actor = userRepository.findById(actorId).orElse(null);
        }

        repository.save(ArchiveEvent.builder()
                .entityType(entityType)
                .entityId(entityId)
                .action(action)
                .occurredAt(OffsetDateTime.now())
                .actor(actor)
                .reason(reason == null || reason.isBlank() ? null : reason.trim())
                .build());
    }

    /** Of {@code entityIds}, the ones last archived with exactly this reason. */
    @Transactional(readOnly = true)
    public List<Long> lastArchivedFor(ArchiveEntityType entityType, Collection<Long> entityIds, String reason) {
        return entityIds.isEmpty() ? List.of() : repository.findLastArchivedFor(entityType, entityIds, reason);
    }

    /** An object's whole life in and out of the archive, newest first. */
    @Transactional(readOnly = true)
    public List<ArchiveEvent> history(ArchiveEntityType entityType, Long entityId) {
        return repository.findByEntityTypeAndEntityIdOrderByOccurredAtDescIdDesc(entityType, entityId);
    }
}
