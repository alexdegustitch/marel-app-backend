package com.aleksandarparipovic.marel_app.dashboard.board;

import com.aleksandarparipovic.marel_app.dashboard.board.OrdersBoardQueryRepository.RecentWork;
import com.aleksandarparipovic.marel_app.dashboard.board.dto.OrdersBoard.Pace;
import com.aleksandarparipovic.marel_app.production_order_progress.dto.OrderProgressSummary;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

class OrdersPaceTest {

    private static final LocalDate THU = LocalDate.of(2026, 12, 17);
    private static final Set<LocalDate> WORKING = THU.minusDays(10).datesUntil(THU.plusDays(30))
            .filter(d -> d.getDayOfWeek().getValue() < 6).collect(Collectors.toSet());

    private static OrderProgressSummary progress(long done, long required) {
        return new OrderProgressSummary(1L, true, BigDecimal.ZERO, required, done, 0, 0, 0);
    }

    private static OrdersBoardService.PaceReading read(LocalDate deadline, long done, RecentWork recent) {
        return OrdersBoardService.pace(THU, deadline, progress(done, 1000), recent, WORKING);
    }

    @Test
    @DisplayName("needed is what is left over the working days to the deadline, the deadline included")
    void needed() {
        // Thu, Fri, Mon, Tue: 4 working days for 400 pieces.
        var r = read(THU.plusDays(5), 600, new RecentWork(300, THU.minusDays(3), 0));
        assertThat(r.needed()).isEqualTo(100);
        assertThat(r.perDay()).isEqualTo(100);
        assertThat(r.pace()).isEqualTo(Pace.ON_TRACK);
    }

    @Test
    @DisplayName("too slow is BEHIND, untouched is IDLE, and untouched but late is BEHIND")
    void verdicts() {
        assertThat(read(THU.plusDays(5), 600, new RecentWork(30, THU.minusDays(3), 0)).pace()).isEqualTo(Pace.BEHIND);
        assertThat(read(THU.plusDays(5), 0, null).pace()).isEqualTo(Pace.IDLE);
        assertThat(read(THU.minusDays(1), 0, null).pace()).isEqualTo(Pace.BEHIND);
        assertThat(read(null, 0, null).pace()).isEqualTo(Pace.NO_DEADLINE);
        assertThat(read(THU.minusDays(1), 1000, null).pace()).isEqualTo(Pace.DONE);
        assertThat(OrdersBoardService.pace(THU, THU, OrderProgressSummary.withoutScope(1L), null, WORKING).pace())
                .isEqualTo(Pace.NO_SCOPE);
    }

    @Test
    @DisplayName("an order started today is measured by today")
    void startedToday() {
        assertThat(read(THU.plusDays(5), 600, new RecentWork(0, THU, 250)).perDay()).isEqualTo(250);
    }
}
