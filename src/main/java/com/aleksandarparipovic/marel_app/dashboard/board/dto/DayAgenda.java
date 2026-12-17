package com.aleksandarparipovic.marel_app.dashboard.board.dto;

import com.aleksandarparipovic.marel_app.dashboard.dto.AdminDashboardResponse.NonWorkingDayRow;

import java.time.LocalDate;
import java.util.List;

/** Who is away in the coming weeks, which days nobody works, whose trial period ends. */
public record DayAgenda(
        LocalDate from,
        LocalDate to,
        long absentToday,
        /** How many people are away at any time in the window; {@code absences} may hold fewer. */
        int absentPeople,
        List<AbsenceSpan> absences,
        List<NonWorkingDayRow> nonWorkingDays,
        List<ProbationEnd> probationEnds
) {

    public enum AbsenceKind { VACATION, SICK, OTHER }

    public record AbsenceSpan(
            Long employeeId,
            String employeeName,
            AbsenceKind kind,
            String categoryName,
            LocalDate from,
            LocalDate to
    ) {}

    public record ProbationEnd(Long employeeId, String employeeName, LocalDate date) {}
}
