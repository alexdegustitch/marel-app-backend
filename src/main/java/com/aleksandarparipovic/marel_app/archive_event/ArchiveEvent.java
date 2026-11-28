package com.aleksandarparipovic.marel_app.archive_event;

import com.aleksandarparipovic.marel_app.user.User;
import jakarta.persistence.*;
import lombok.*;

import java.time.OffsetDateTime;

/**
 * One archive/restore DECISION on an archivable object (V79).
 *
 * <p>The object's own {@code archived_at} answers "is it archived NOW"; this
 * table answers "what happened to it over time" — which the row cannot,
 * because a restore wipes its archive columns. Append-only: rows are written
 * by {@link ArchiveEventService} and never updated or deleted.
 *
 * <p>Deliberately no foreign key to the object: a deleted operation (allowed
 * when nothing ever used it) may leave its events behind as history of the
 * decision, which a hard FK would forbid.
 */
@Entity
@Table(name = "archive_events")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ArchiveEvent {

    public enum Action { ARCHIVE, RESTORE }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(name = "entity_type", nullable = false, length = 40)
    private ArchiveEntityType entityType;

    @Column(name = "entity_id", nullable = false)
    private Long entityId;

    @Enumerated(EnumType.STRING)
    @Column(name = "action", nullable = false, length = 10)
    private Action action;

    @Column(name = "occurred_at", nullable = false)
    private OffsetDateTime occurredAt;

    /** Null when no signed-in actor made the decision (seed, maintenance). */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "actor_user_id")
    private User actor;

    @Column(name = "reason", length = 500)
    private String reason;
}
