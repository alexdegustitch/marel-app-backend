package com.aleksandarparipovic.marel_app.display_name;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface DisplayNameOverrideRepository extends JpaRepository<DisplayNameOverride, Long> {

    List<DisplayNameOverride> findAllByRoleName(String roleName);

    Optional<DisplayNameOverride> findByEntityTypeAndEntityIdAndRoleName(
            DisplayNameEntityType entityType, Long entityId, String roleName);

    /** Hard-deleted entities take their overrides with them (every role's). */
    @Modifying
    @Query("DELETE FROM DisplayNameOverride o WHERE o.entityType = :entityType AND o.entityId IN :entityIds")
    void deleteAllForEntities(@Param("entityType") DisplayNameEntityType entityType,
                              @Param("entityIds") List<Long> entityIds);
}
