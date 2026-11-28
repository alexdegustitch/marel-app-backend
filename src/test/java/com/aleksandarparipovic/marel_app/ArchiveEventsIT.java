package com.aleksandarparipovic.marel_app;

import com.aleksandarparipovic.marel_app.archive_event.ArchiveEntityType;
import com.aleksandarparipovic.marel_app.archive_event.ArchiveEvent;
import com.aleksandarparipovic.marel_app.archive_event.ArchiveEventService;
import com.aleksandarparipovic.marel_app.employee_record.EmployeeRecordArchiveService;
import com.aleksandarparipovic.marel_app.support.AbstractIntegrationTest;
import com.aleksandarparipovic.marel_app.support.PayrollScenarioFixture;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Archiving and restoring leave a readable trail (V79).
 *
 * <p>WHY THIS EXISTS. The entity row remembers only its LAST archiving, and a
 * restore wipes even that — the karton restore nulls archived_at, archived_by
 * and archive_reason in one move. So before V79, "this karton was archived on
 * the 3rd and brought back on the 5th" was a fact nobody could print. The
 * event log is that fact's home, and this test pins the two properties the
 * pages rely on: every decision writes exactly one row, and the history
 * survives the restore that cleans the entity.
 */
@Transactional
class ArchiveEventsIT extends AbstractIntegrationTest {

    @Autowired private EmployeeRecordArchiveService kartonArchiveService;
    @Autowired private ArchiveEventService archiveEventService;
    @Autowired private PayrollScenarioFixture fixture;

    @Test
    @DisplayName("a karton's archive and restore each write one event, newest first")
    void kartonLifeIsRecorded() {
        PayrollScenarioFixture.Scenario scenario = fixture.scenario().build();
        Long kartonId = scenario.employeeRecord().getId();

        kartonArchiveService.archive(kartonId, "pogrešan mesec");
        kartonArchiveService.restore(kartonId);

        List<ArchiveEvent> history =
                archiveEventService.history(ArchiveEntityType.EMPLOYEE_RECORD, kartonId);

        assertThat(history).hasSize(2);
        // Newest first: the restore, then the archive it undid.
        assertThat(history.get(0).getAction()).isEqualTo(ArchiveEvent.Action.RESTORE);
        assertThat(history.get(1).getAction()).isEqualTo(ArchiveEvent.Action.ARCHIVE);
        // The reason lives on, although the restore just nulled it on the row.
        assertThat(history.get(1).getReason()).isEqualTo("pogrešan mesec");
        // No security context in this test — recorded with no actor, not refused.
        assertThat(history.get(0).getActor()).isNull();
    }

    @Test
    @DisplayName("an object with no decisions has an empty history, not an error")
    void emptyHistoryIsEmpty() {
        assertThat(archiveEventService.history(ArchiveEntityType.PRODUCT, 424242L)).isEmpty();
    }
}
