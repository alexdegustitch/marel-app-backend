package com.aleksandarparipovic.marel_app.display_name;

import jakarta.persistence.*;
import lombok.*;

import java.time.OffsetDateTime;

/**
 * The name one ROLE sees for one entity instead of its standard name.
 *
 * <p>Keys on {@code role_name} (lowercase-canonical), the payroll_field_access
 * convention, so every user of the role sees the same name. {@code entity_id}
 * is polymorphic per {@code entity_type} and carries no FK; the deletion
 * services clean up after a hard delete.
 */
@Entity
@Table(name = "display_name_overrides")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class DisplayNameOverride {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(name = "entity_type", nullable = false, length = 40)
    private DisplayNameEntityType entityType;

    @Column(name = "entity_id", nullable = false)
    private Long entityId;

    @Column(name = "role_name", nullable = false, length = 50)
    private String roleName;

    @Column(name = "display_name", nullable = false)
    private String displayName;

    @Column(name = "created_by", updatable = false)
    private Long createdBy;

    @Column(name = "created_at", updatable = false, insertable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_by")
    private Long updatedBy;

    @Column(name = "updated_at", insertable = false, updatable = false)
    private OffsetDateTime updatedAt;
}
