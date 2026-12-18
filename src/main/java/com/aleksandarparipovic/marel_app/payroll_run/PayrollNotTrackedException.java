package com.aleksandarparipovic.marel_app.payroll_run;

/**
 * Somebody opened the obračun of a worker whose obračun this system does not
 * keep ({@code employees.payroll_tracked = false}).
 *
 * <p>Not "not found": the karton exists and the worker is real. The screen says
 * why there is nothing to open and where that is changed.
 */
public class PayrollNotTrackedException extends RuntimeException {

    public PayrollNotTrackedException(String workerName) {
        super("Za radnika " + (workerName == null ? "" : workerName + " ")
                + "se ne vodi obračun. To se menja na stranici radnika.");
    }
}
