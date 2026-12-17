package com.aleksandarparipovic.marel_app.dashboard.board;

import com.aleksandarparipovic.marel_app.dashboard.DashboardQueryRepository;
import com.aleksandarparipovic.marel_app.dashboard.SupervisorDashboardQueryRepository;
import com.aleksandarparipovic.marel_app.dashboard.board.DayBoardQueryRepository.AbsentDay;
import com.aleksandarparipovic.marel_app.dashboard.board.dto.DayAgenda;
import com.aleksandarparipovic.marel_app.dashboard.board.dto.DayAgenda.AbsenceSpan;
import com.aleksandarparipovic.marel_app.dashboard.board.dto.PayrollMonth;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/** The calendar strip and the previous month's payroll. */
@Service
@RequiredArgsConstructor
public class DayBoardService {

    /** Three weeks and a day: long enough to see the next holiday coming. */
    static final int AGENDA_DAYS = 22;

    /** People drawn on the strip; the rest are a number and the calendar page. */
    private static final int AGENDA_PEOPLE = 12;

    private static final int MAX_DAYS_OFF = AGENDA_DAYS;

    private final DayBoardQueryRepository repository;
    private final DashboardQueryRepository calendarRepository;
    private final SupervisorDashboardQueryRepository supervisorRepository;

    @Transactional(readOnly = true)
    public DayAgenda agenda(LocalDate today) {
        LocalDate to = today.plusDays(AGENDA_DAYS - 1L);
        List<AbsentDay> days = repository.findAbsentDays(today, to);

        List<AbsenceSpan> spans = spans(days);
        // Whoever is away soonest first; one person's spans stay together.
        List<Long> people = spans.stream()
                .sorted(Comparator.comparing(AbsenceSpan::from)
                        .thenComparing(AbsenceSpan::to, Comparator.reverseOrder())
                        .thenComparing(AbsenceSpan::employeeName))
                .map(AbsenceSpan::employeeId)
                .distinct()
                .toList();
        List<Long> shown = people.subList(0, Math.min(people.size(), AGENDA_PEOPLE));

        return new DayAgenda(
                today, to,
                days.stream().filter(d -> d.day().equals(today)).map(AbsentDay::employeeId).distinct().count(),
                people.size(),
                spans.stream()
                        .filter(s -> shown.contains(s.employeeId()))
                        .sorted(Comparator.comparingInt((AbsenceSpan s) -> shown.indexOf(s.employeeId()))
                                .thenComparing(AbsenceSpan::from))
                        .toList(),
                calendarRepository.findUpcomingNonWorkingDays(today, MAX_DAYS_OFF).stream()
                        .filter(d -> d.date() != null && !d.date().isAfter(to))
                        .toList(),
                repository.findProbationEnds(today, to));
    }

    /** Consecutive days of one person in one category become one span. */
    static List<AbsenceSpan> spans(List<AbsentDay> days) {
        List<AbsentDay> sorted = days.stream()
                .sorted(Comparator.comparing(AbsentDay::employeeId)
                        .thenComparing(AbsentDay::categoryName, Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(AbsentDay::day))
                .toList();
        List<AbsenceSpan> spans = new ArrayList<>();
        for (AbsentDay d : sorted) {
            AbsenceSpan last = spans.isEmpty() ? null : spans.get(spans.size() - 1);
            if (last != null
                    && last.employeeId().equals(d.employeeId())
                    && java.util.Objects.equals(last.categoryName(), d.categoryName())
                    && !d.day().isAfter(last.to().plusDays(1))) {
                spans.set(spans.size() - 1, new AbsenceSpan(last.employeeId(), last.employeeName(),
                        last.kind(), last.categoryName(), last.from(), d.day()));
            } else {
                spans.add(new AbsenceSpan(d.employeeId(), d.employeeName(), d.kind(),
                        d.categoryName(), d.day(), d.day()));
            }
        }
        return spans;
    }

    /** The PREVIOUS month: the one being handed over while this one is worked. */
    @Transactional(readOnly = true)
    public PayrollMonth payrollMonth(LocalDate today) {
        YearMonth month = YearMonth.from(today).minusMonths(1);
        LocalDate from = month.atDay(1);
        LocalDate to = month.atEndOfMonth();
        Map<Long, String> statuses = repository.findPayrollStatuses(from, to);

        int sent = 0, approved = 0, ready = 0, incomplete = 0;
        for (var worker : supervisorRepository.findRecordReadiness(from, to)) {
            String status = statuses.getOrDefault(worker.employeeId(), "");
            switch (status) {
                case "SENT", "LOCKED" -> sent++;
                case "APPROVED" -> approved++;
                default -> {
                    if (worker.employeeRecordId() != null && worker.missingDays() == 0) {
                        ready++;
                    } else {
                        incomplete++;
                    }
                }
            }
        }
        return new PayrollMonth(month.getYear(), month.getMonthValue(),
                sent + approved + ready + incomplete, sent, approved, ready, incomplete,
                calendarRepository.countReadyPayrolls());
    }
}
