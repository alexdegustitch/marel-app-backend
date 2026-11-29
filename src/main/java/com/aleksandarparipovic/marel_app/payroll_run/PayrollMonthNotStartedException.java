package com.aleksandarparipovic.marel_app.payroll_run;

import lombok.Getter;

/**
 * Somebody opened an employee's payroll in a month whose payroll has not been
 * started yet.
 *
 * <p>Not a failure of the screen: the karton and its monthly figures exist, but
 * a payroll month is something a person starts ("Kreiraj kartone", or "Pokreni
 * obračun za mesec") — adding one worker, or entering their first shift, does
 * not start a whole month behind the administrator's back. The client is meant
 * to OFFER that step, so the month travels with the refusal.
 */
@Getter
public class PayrollMonthNotStartedException extends RuntimeException {

    private final int year;
    private final int month;

    public PayrollMonthNotStartedException(int year, int month) {
        super("Obračun za " + String.format("%02d", month) + "." + year
                + ". još nije pokrenut. Pokrenite obračun za mesec pa ga otvorite ponovo.");
        this.year = year;
        this.month = month;
    }
}
