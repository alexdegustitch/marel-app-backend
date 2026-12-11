package com.aleksandarparipovic.marel_app.archive_event;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;

@Repository
public interface ArchiveEventRepository extends JpaRepository<ArchiveEvent, Long> {

    List<ArchiveEvent> findByEntityTypeAndEntityIdOrderByOccurredAtDescIdDesc(
            ArchiveEntityType entityType, Long entityId);

    /**
     * Of {@code entityIds}, the ones whose LAST decision was an archive with
     * this reason — what a cascade took down and nobody has touched since.
     */
    @Query("""
            select e.entityId from ArchiveEvent e
            where e.entityType = :entityType
              and e.entityId in :entityIds
              and e.action = com.aleksandarparipovic.marel_app.archive_event.ArchiveEvent.Action.ARCHIVE
              and e.reason = :reason
              and not exists (
                  select later.id from ArchiveEvent later
                  where later.entityType = e.entityType
                    and later.entityId = e.entityId
                    and later.id > e.id)
            """)
    List<Long> findLastArchivedFor(@Param("entityType") ArchiveEntityType entityType,
                                   @Param("entityIds") Collection<Long> entityIds,
                                   @Param("reason") String reason);
}
