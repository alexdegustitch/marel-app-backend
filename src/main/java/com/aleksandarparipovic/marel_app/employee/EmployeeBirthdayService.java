package com.aleksandarparipovic.marel_app.employee;

import com.aleksandarparipovic.marel_app.employee.repository.EmployeeRepository;
import com.aleksandarparipovic.marel_app.outbox.OutboxAggregateType;
import com.aleksandarparipovic.marel_app.outbox.OutboxEventPublisher;
import com.aleksandarparipovic.marel_app.outbox.OutboxEventRepository;
import com.aleksandarparipovic.marel_app.outbox.OutboxEventType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

/**
 * Publishes the EMPLOYEE_BIRTHDAY event, once per worker per day.
 *
 * <p>Only live workers are candidates: a birthday is a greeting to a colleague
 * who is here, so the archived ("bivši radnici") are never announced.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class EmployeeBirthdayService {

    private final EmployeeRepository employeeRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final OutboxEventPublisher outboxEventPublisher;

    /** Live workers whose birthday falls on {@code today} (see {@link Birthdays}). */
    @Transactional(readOnly = true)
    public List<Employee> withBirthdayOn(LocalDate today) {
        return employeeRepository.findAllByActiveTrueAndArchivedAtIsNullAndBirthDateIsNotNull()
                .stream()
                .filter(e -> Birthdays.isBirthdayOn(e.getBirthDate(), today))
                .toList();
    }

    /**
     * One event for this worker's birthday — or nothing, when today's event
     * already exists. The outbox row itself is the send-once record, so a job
     * rerun after a crash (or a second application instance) publishes nothing
     * new. Its own transaction per worker: the publisher is MANDATORY, and one
     * broken row must not cost everyone else their greeting.
     */
    @Transactional
    public boolean announce(Long employeeId, String employeeName, ZoneId zone) {
        OffsetDateTime startOfToday = LocalDate.now(zone).atStartOfDay(zone).toOffsetDateTime();
        boolean alreadySent = outboxEventRepository
                .existsByEventTypeAndAggregateTypeAndAggregateIdAndCreatedAtGreaterThanEqual(
                        OutboxEventType.EMPLOYEE_BIRTHDAY, OutboxAggregateType.EMPLOYEE,
                        employeeId, startOfToday);
        if (alreadySent) {
            return false;
        }
        // No actorUserId: a system job, nobody's action.
        outboxEventPublisher.publish(
                OutboxEventType.EMPLOYEE_BIRTHDAY,
                OutboxAggregateType.EMPLOYEE,
                employeeId,
                Map.of("employeeName", employeeName == null ? "" : employeeName));
        log.info("[EmployeeBirthday] Objavljen rođendan za radnika id={}.", employeeId);
        return true;
    }
}
