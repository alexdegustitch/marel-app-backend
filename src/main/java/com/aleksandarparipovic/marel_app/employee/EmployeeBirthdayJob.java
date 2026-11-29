package com.aleksandarparipovic.marel_app.employee;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.ZoneId;

/**
 * The morning birthday sweep.
 *
 * <p>07:00 Europe/Belgrade — after the 06:30 deactivation (so somebody whose
 * last day was yesterday is not congratulated as a colleague), before the
 * 09:00 order reminders. The zone convention follows the other daily jobs.
 *
 * <p>Each worker is their own transaction inside the service and their own
 * try/catch here — one broken row must not cost every other worker their
 * greeting. The outbox row itself is the send-once record, so a rerun after a
 * crash resends nothing.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class EmployeeBirthdayJob {

    private static final ZoneId ZONE = ZoneId.of("Europe/Belgrade");

    private final EmployeeBirthdayService birthdayService;

    @Scheduled(cron = "0 0 7 * * *", zone = "Europe/Belgrade")
    public void runDaily() {
        LocalDate today = LocalDate.now(ZONE);
        int failures = 0;

        for (Employee employee : birthdayService.withBirthdayOn(today)) {
            try {
                birthdayService.announce(employee.getId(), employee.getFullName(), ZONE);
            } catch (RuntimeException ex) {
                failures++;
                log.error("[EmployeeBirthday] Radnik {} nije obrađen", employee.getId(), ex);
            }
        }

        if (failures > 0) {
            log.warn("[EmployeeBirthday] Jutarnja provera završena uz {} grešaka.", failures);
        }
    }
}
