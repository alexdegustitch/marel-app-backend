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

    record Described(String label, String path) {
    }
}
