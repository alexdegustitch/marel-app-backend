package com.aleksandarparipovic.marel_app.dashboard.board.dto;

/**
 * Where the previous month's payroll stands, one worker counted exactly once.
 *
 * @param sent         handed over or already locked
 * @param approved     approved by the administrator, not handed over yet
 * @param readyToApprove every required day is entered, nobody approved it yet
 * @param waitingForLock handed over and not locked, whatever the month: the director's pile
 * @param incomplete   a required day holds no shift, or there is no karton
 */
public record PayrollMonth(
        int year,
        int month,
        int employees,
        int sent,
        int approved,
        int readyToApprove,
        int incomplete,
        long waitingForLock
) {}
