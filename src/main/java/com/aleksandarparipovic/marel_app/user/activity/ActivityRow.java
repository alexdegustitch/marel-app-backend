package com.aleksandarparipovic.marel_app.user.activity;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.OffsetDateTime;

/**
 * One {@code audit_logs} row, with its table and action already named.
 *
 * @param changes for insert/delete the whole row; for update {@code {column: {old, new}}}
 */
public record ActivityRow(
        long id,
        OffsetDateTime changeTime,
        String table,
        String action,
        Long recordId,
        JsonNode changes
) {
}
