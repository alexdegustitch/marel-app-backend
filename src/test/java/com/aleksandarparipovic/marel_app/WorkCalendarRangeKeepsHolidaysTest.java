package com.aleksandarparipovic.marel_app;

import com.aleksandarparipovic.marel_app.bonus_calendar_sync.BonusCalendarSyncService;
import com.aleksandarparipovic.marel_app.work_calendar_day.SerbianHolidayCalculator;
import com.aleksandarparipovic.marel_app.work_calendar_day.WorkCalendarDay;
import com.aleksandarparipovic.marel_app.work_calendar_day.WorkCalendarDayMapper;
import com.aleksandarparipovic.marel_app.work_calendar_day.WorkCalendarDayService;
import com.aleksandarparipovic.marel_app.work_calendar_day.WorkCalendarDayType;
import com.aleksandarparipovic.marel_app.work_calendar_day.dto.UpdateWorkCalendarDayRequest;
import com.aleksandarparipovic.marel_app.work_calendar_day.repository.WorkCalendarDayRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

/** A range laid over public holidays: they stay when asked to, and are overwritten otherwise. */
@ExtendWith(MockitoExtension.class)
class WorkCalendarRangeKeepsHolidaysTest {

    private static final LocalDate FROM = LocalDate.of(2026, 4, 30);
    private static final LocalDate LABOUR_DAY = LocalDate.of(2026, 5, 1);
    private static final LocalDate TO = LocalDate.of(2026, 5, 2);

    @Mock private WorkCalendarDayRepository repository;
    @Mock private WorkCalendarDayMapper mapper;
    @Mock private SerbianHolidayCalculator holidayCalculator;
    @Mock private BonusCalendarSyncService bonusCalendarSyncService;
    @InjectMocks private WorkCalendarDayService service;
    @Captor private ArgumentCaptor<List<WorkCalendarDay>> saved;

    private WorkCalendarDay holiday;

    @BeforeEach
    void setUp() {
        holiday = WorkCalendarDay.builder()
                .calendarDate(LABOUR_DAY).dayType(WorkCalendarDayType.HOLIDAY).label("Praznik rada").build();
        when(repository.findByCalendarDateBetweenOrderByCalendarDateAsc(any(), any())).thenReturn(List.of(holiday));
    }

    private List<LocalDate> savedDates() {
        verify(repository).saveAll(saved.capture());
        return saved.getValue().stream().map(WorkCalendarDay::getCalendarDate).toList();
    }

    private static UpdateWorkCalendarDayRequest request(WorkCalendarDayType type) {
        return new UpdateWorkCalendarDayRequest(type, "Novi naziv", null);
    }

    @Test
    @DisplayName("keepHolidays leaves the holiday as it was and still syncs both months")
    void keepsHolidays() {
        service.updateRange(FROM, TO, true, request(WorkCalendarDayType.COLLECTIVE_LEAVE));

        assertThat(savedDates()).containsExactly(FROM, TO);
        assertThat(holiday.getDayType()).isEqualTo(WorkCalendarDayType.HOLIDAY);
        assertThat(holiday.getLabel()).isEqualTo("Praznik rada");
        verify(bonusCalendarSyncService).syncMonth(2026, 4);
        verify(bonusCalendarSyncService).syncMonth(2026, 5);
        verifyNoMoreInteractions(bonusCalendarSyncService);
    }

    @Test
    @DisplayName("without it the whole range is overwritten, as before")
    void overwritesByDefault() {
        service.updateRange(FROM, TO, false, request(WorkCalendarDayType.COLLECTIVE_LEAVE));

        assertThat(savedDates()).containsExactly(FROM, LABOUR_DAY, TO);
        assertThat(holiday.getDayType()).isEqualTo(WorkCalendarDayType.COLLECTIVE_LEAVE);
    }

    @Test
    @DisplayName("marking the range as a holiday renames the holidays in it")
    void holidayRangeIgnoresTheFlag() {
        service.updateRange(FROM, TO, true, request(WorkCalendarDayType.HOLIDAY));

        assertThat(savedDates()).containsExactly(FROM, LABOUR_DAY, TO);
        assertThat(holiday.getLabel()).isEqualTo("Novi naziv");
    }
}
