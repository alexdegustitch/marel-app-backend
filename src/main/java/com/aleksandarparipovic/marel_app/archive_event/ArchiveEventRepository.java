package com.aleksandarparipovic.marel_app.archive_event;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ArchiveEventRepository extends JpaRepository<ArchiveEvent, Long> {

    List<ArchiveEvent> findByEntityTypeAndEntityIdOrderByOccurredAtDescIdDesc(
            ArchiveEntityType entityType, Long entityId);
}
