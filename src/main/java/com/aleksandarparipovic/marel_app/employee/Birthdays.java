package com.aleksandarparipovic.marel_app.employee;

import java.time.LocalDate;

/**
 * The one definition of "is today this person's birthday".
 *
 * <p>Shared by the daily birthday job and every DTO that carries a birthday
 * flag, so the badge on a screen and the notification in the bell can never
 * disagree about whose day it is.
 */
public final class Birthdays {

    private Birthdays() {
    }

    /**
     * Month and day match — with one convention: a person born on 29 February
     * is celebrated on 28 February in a year that has no 29th, rather than
     * skipped for three years out of four.
     */
    public static boolean isBirthdayOn(LocalDate birthDate, LocalDate today) {
        if (birthDate == null || today == null) {
            return false;
        }
        if (birthDate.getMonthValue() == today.getMonthValue()
                && birthDate.getDayOfMonth() == today.getDayOfMonth()) {
            return true;
        }
        return birthDate.getMonthValue() == 2 && birthDate.getDayOfMonth() == 29
                && today.getMonthValue() == 2 && today.getDayOfMonth() == 28
                && !today.isLeapYear();
    }
}
