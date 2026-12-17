package com.aleksandarparipovic.marel_app;

import com.aleksandarparipovic.marel_app.work_calendar_day.SerbianHolidayCalculator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** The day a Sunday holiday moves to must be one that would otherwise be worked. */
class SerbianHolidayCalculatorTest {

    private final SerbianHolidayCalculator calculator = new SerbianHolidayCalculator();

    private List<LocalDate> substitutes(int year) {
        return calculator.getHolidays(year).entrySet().stream()
                .filter(e -> e.getValue().startsWith("Zamena za praznik"))
                .map(Map.Entry::getKey)
                .toList();
    }

    @Test
    @DisplayName("15 February on a Sunday: the 16th keeps its own name and the 17th is off")
    void statehoodDay2026() {
        Map<LocalDate, String> holidays = calculator.getHolidays(2026);

        assertThat(holidays)
                .containsEntry(LocalDate.of(2026, 2, 15), "Dan državnosti Srbije")
                .containsEntry(LocalDate.of(2026, 2, 16), "Dan državnosti Srbije")
                .containsEntry(LocalDate.of(2026, 2, 17), "Zamena za praznik (Dan državnosti Srbije)");
        assertThat(substitutes(2026)).containsExactly(LocalDate.of(2026, 2, 17));
    }

    @Test
    @DisplayName("16 February on a Sunday moves to the 17th")
    void statehoodDay2025() {
        assertThat(substitutes(2025)).containsExactly(LocalDate.of(2025, 2, 17));
    }

    @Test
    @DisplayName("2 May on Easter Sunday: Easter Monday is off anyway, so the 4th is too")
    void labourDayOverEaster2027() {
        assertThat(calculator.getHolidays(2027))
                .containsEntry(LocalDate.of(2027, 4, 30), "Veliki petak")
                .containsEntry(LocalDate.of(2027, 5, 3), "Uskršnji ponedeljak");
        assertThat(substitutes(2027)).containsExactly(LocalDate.of(2027, 5, 4));
    }

    @Test
    @DisplayName("1 January on a Sunday moves past the 2nd, 2 January on a Sunday to the 3rd")
    void newYear() {
        assertThat(substitutes(2023)).containsExactly(LocalDate.of(2023, 1, 3));
        assertThat(substitutes(2028)).containsExactly(LocalDate.of(2028, 1, 3));
    }

    @Test
    @DisplayName("a year with no holiday on a Sunday has no substitutes")
    void plainYear() {
        assertThat(substitutes(2019)).isEmpty();
        assertThat(calculator.getHolidays(2019)).hasSize(12);
    }
}
