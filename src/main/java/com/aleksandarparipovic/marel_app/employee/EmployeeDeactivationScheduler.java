package com.aleksandarparipovic.marel_app.employee;

import com.aleksandarparipovic.marel_app.archive_event.ArchiveEntityType;
import com.aleksandarparipovic.marel_app.archive_event.ArchiveEvent;
import com.aleksandarparipovic.marel_app.archive_event.ArchiveEventService;
import com.aleksandarparipovic.marel_app.employee.repository.EmployeeRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;

@Slf4j
@Component
@RequiredArgsConstructor
public class EmployeeDeactivationScheduler {

    private static final DateTimeFormatter SERBIAN_DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy.");

    private final EmployeeRepository employeeRepository;
    private final ArchiveEventService archiveEventService;

    /**
     * Svaki dan u 06:30 po srpskom vremenu (Europe/Belgrade).
     * Proverava sve aktivne zaposlene kojima je employment_end_date setovan
     * i manji ili jednak danas — i setuje im active = false.
     */
    @Scheduled(cron = "0 30 6 * * *", zone = "Europe/Belgrade")
    @Transactional
    public void deactivateEmployeesWithExpiredEndDate() {
        LocalDate today = LocalDate.now();

        List<Employee> expired = employeeRepository.findActiveEmployeesWithExpiredEndDate(today);

        if (expired.isEmpty()) {
            log.info("[EmployeeDeactivationScheduler] Nema zaposlenih za deaktivaciju ({}).", today);
            return;
        }

        for (Employee employee : expired) {
            employee.setActive(false);
            /*
             * The decision log (V79). The DB trigger stamps archived_at the
             * moment is_active goes false, so without this row the banner's
             * history had a gap: a worker whose scheduled end date expired
             * showed as archived with no event saying when or why. The actor
             * is null — a system job, same as a seed row.
             */
            archiveEventService.record(ArchiveEntityType.EMPLOYEE, employee.getId(),
                    ArchiveEvent.Action.ARCHIVE,
                    "Prestanak rada " + employee.getEmploymentEndDate().format(SERBIAN_DATE)
                            + " (automatski)");
            log.info("[EmployeeDeactivationScheduler] Deaktiviran zaposleni id={}, employeeNo={}, employmentEndDate={}.",
                    employee.getId(), employee.getEmployeeNo(), employee.getEmploymentEndDate());
        }

        employeeRepository.saveAll(expired);
        log.info("[EmployeeDeactivationScheduler] Ukupno deaktiviranih zaposlenih: {}.", expired.size());
    }
}
