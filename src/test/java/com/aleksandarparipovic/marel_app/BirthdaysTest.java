package com.aleksandarparipovic.marel_app;

import com.aleksandarparipovic.marel_app.employee.Birthdays;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The one definition of "is today this person's birthday", including the
 * 29-February convention: celebrated on 28 February in a year with no 29th.
 */
class BirthdaysTest {

    @Test
    @DisplayName("month and day decide; the year does not")
    void monthAndDayDecide() {
        assertThat(Birthdays.isBirthdayOn(
                LocalDate.of(1985, 11, 29), LocalDate.of(2026, 11, 29))).isTrue();
        assertThat(Birthdays.isBirthdayOn(
                LocalDate.of(1985, 11, 29), LocalDate.of(2026, 11, 28))).isFalse();
        assertThat(Birthdays.isBirthdayOn(
                LocalDate.of(1985, 3, 1), LocalDate.of(2026, 11, 29))).isFalse();
    }

    @Test
    @DisplayName("29 February is celebrated on 28 February in a non-leap year")
    void februaryTwentyNinth() {
        LocalDate leapBirth = LocalDate.of(1996, 2, 29);

        // Leap year: the real day, and only the real day.
        assertThat(Birthdays.isBirthdayOn(leapBirth, LocalDate.of(2028, 2, 29))).isTrue();
        assertThat(Birthdays.isBirthdayOn(leapBirth, LocalDate.of(2028, 2, 28))).isFalse();

        // Non-leap year: the 28th stands in; 1 March does not.
        assertThat(Birthdays.isBirthdayOn(leapBirth, LocalDate.of(2026, 2, 28))).isTrue();
        assertThat(Birthdays.isBirthdayOn(leapBirth, LocalDate.of(2026, 3, 1))).isFalse();

        // Somebody born ON a 28 February is unaffected by the convention.
        assertThat(Birthdays.isBirthdayOn(
                LocalDate.of(1990, 2, 28), LocalDate.of(2026, 2, 28))).isTrue();
    }

    @Test
    @DisplayName("null on either side is simply not a birthday")
    void nullsAreFalse() {
        assertThat(Birthdays.isBirthdayOn(null, LocalDate.of(2026, 11, 29))).isFalse();
        assertThat(Birthdays.isBirthdayOn(LocalDate.of(1985, 11, 29), null)).isFalse();
    }
}
