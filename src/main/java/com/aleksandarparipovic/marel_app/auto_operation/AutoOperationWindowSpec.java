package com.aleksandarparipovic.marel_app.auto_operation;

import java.time.LocalTime;

/**
 * A rule's window, held together: WHEN inside the shift the operation falls.
 * One validation for both doors (the šifarnik and the employee's assignments),
 * so a row the database CHECK would refuse is explained in Serbian first.
 */
public record AutoOperationWindowSpec(
        AutoOperationCoverage coverage,
        Integer durationMin,
        LocalTime startTime,
        LocalTime endTime
) {

    public static AutoOperationWindowSpec from(EmployeeAutoOperation row) {
        return new AutoOperationWindowSpec(
                row.getCoverage(), row.getDurationMin(), row.getStartTime(), row.getEndTime());
    }

    /**
     * Each coverage carries exactly the fields it needs — the same statement
     * chk_eao_window makes, said before the insert and in Serbian.
     */
    public void validate() {
        switch (coverage) {
            case FULL_SHIFT -> require(durationMin == null && startTime == null && endTime == null,
                    "„Cela smena“ ne nosi ni trajanje ni vremena — uklonite ih.");
            case SHIFT_END, SHIFT_START -> {
                require(durationMin != null && durationMin > 0,
                        "Unesite trajanje u minutima (veće od 0).");
                require(startTime == null && endTime == null,
                        "Trajanje u minutima i vremena „od–do“ se ne kombinuju — izaberite jedno.");
            }
            case FIXED -> {
                require(startTime != null && endTime != null,
                        "Unesite oba vremena („od“ i „do“).");
                require(!startTime.equals(endTime),
                        "Vremena „od“ i „do“ ne mogu biti ista.");
                require(durationMin == null,
                        "Trajanje u minutima i vremena „od–do“ se ne kombinuju — izaberite jedno.");
            }
        }
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new IllegalArgumentException(message);
        }
    }
}
