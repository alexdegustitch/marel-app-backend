package com.aleksandarparipovic.marel_app.auto_operation;

/**
 * WHEN inside a shift an automatic operation falls — a rule over the shift's
 * actual window, never clock times of a particular day, so it follows whatever
 * hours the shift really gets (per-employee hours included).
 */
public enum AutoOperationCoverage {
    /** The whole shift — e.g. "Rad u kancelariji" for the administration. */
    FULL_SHIFT,
    /** The last {@code durationMin} minutes — e.g. Higijena's 15. */
    SHIFT_END,
    /** The first {@code durationMin} minutes. */
    SHIFT_START,
    /** A stated start–end window (may cross midnight, like shift III's break). */
    FIXED
}
