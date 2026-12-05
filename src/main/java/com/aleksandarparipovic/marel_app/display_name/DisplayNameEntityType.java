package com.aleksandarparipovic.marel_app.display_name;

/**
 * The kinds of entity a role may rename for itself. The database column is a
 * plain varchar on purpose: adding a kind here is the whole schema change.
 */
public enum DisplayNameEntityType {
    PRODUCT,
    OPERATION;

    /** Parses a path segment case-insensitively; a 400 with a Serbian sentence otherwise. */
    public static DisplayNameEntityType fromPath(String raw) {
        try {
            return valueOf(raw.toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException | NullPointerException ex) {
            throw new IllegalArgumentException("Nepoznat tip entiteta: " + raw);
        }
    }
}
