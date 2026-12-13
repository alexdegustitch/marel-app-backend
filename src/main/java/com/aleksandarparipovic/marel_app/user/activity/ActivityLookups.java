package com.aleksandarparipovic.marel_app.user.activity;

/**
 * What the translator needs from the live database, behind a seam so the
 * translation itself stays a pure, unit-tested function.
 */
public interface ActivityLookups {

    /** What a thing is called today and where it opens; null when it no longer exists. */
    Described describe(ActivityEntity entity, long id);

    /**
     * One foreign-key column of a row as it is today — how an update of a part
     * (which records only what changed) finds its whole. Null when the row is gone.
     */
    Long column(String table, long id, String column);

    /**
     * The last whole row the audit kept of a thing — its insert, or the row
     * deleted. How a thing that no longer exists is still named when the event
     * in hand is an update (which records only what changed). Null when the
     * audit never saw it whole.
     */
    default com.fasterxml.jackson.databind.JsonNode lastKnownRow(String table, long id) {
        return null;
    }

    record Described(String label, String path) {
    }
}
