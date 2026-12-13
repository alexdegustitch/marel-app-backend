package com.aleksandarparipovic.marel_app.user.activity;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * One thing a person did — one save, or a short run of the same save on several
 * things ("Kreirana operacija" for four operations added in a row).
 *
 * @param key        stable id for the list (change time + first audit row)
 * @param kind       CREATE, UPDATE, DELETE, ARCHIVE, RESTORE, STATUS, NOTE, PHOTO — picks the icon
 * @param entityType {@link ActivityEntity} name — picks the icon's subject
 * @param title      the sentence without the thing's name: "Kreiran proizvodni nalog"
 * @param entities   what it was done to; the first is the headline, the rest "+N"
 * @param details    up to three short facts: changed fields, a note's text, parts touched
 * @param moreDetails how many further changed fields were left out
 */
public record ActivityEventDto(
        String key,
        OffsetDateTime occurredAt,
        String kind,
        String entityType,
        String title,
        List<EntityRef> entities,
        List<Detail> details,
        int moreDetails
) {
    /** @param path the app route to open it, or null when it no longer exists or has no page */
    public record EntityRef(Long id, String label, String path) {
    }

    /** A changed field ({@code from} → {@code to}) or a plain fact ({@code from} null). */
    public record Detail(String label, String from, String to) {
    }
}
