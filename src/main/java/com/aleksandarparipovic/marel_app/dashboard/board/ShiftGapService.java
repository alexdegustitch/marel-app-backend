package com.aleksandarparipovic.marel_app.dashboard.board;

import com.aleksandarparipovic.marel_app.dashboard.board.ShiftGapQueryRepository.ShiftReview;
import com.aleksandarparipovic.marel_app.dashboard.board.ShiftGapQueryRepository.ShiftSegment;
import com.aleksandarparipovic.marel_app.dashboard.board.dto.ShiftGaps.Day;
import com.aleksandarparipovic.marel_app.dashboard.board.dto.ShiftGaps.Earlier;
import com.aleksandarparipovic.marel_app.dashboard.board.dto.ShiftGaps.EarlierGap;
import com.aleksandarparipovic.marel_app.dashboard.board.dto.ShiftGaps.Gap;
import com.aleksandarparipovic.marel_app.dashboard.board.dto.ShiftGaps.ReviewItem;
import com.aleksandarparipovic.marel_app.dashboard.board.dto.ShiftGaps.Segment;
import com.aleksandarparipovic.marel_app.dashboard.board.dto.ShiftGaps.ShiftRow;
import com.aleksandarparipovic.marel_app.display_name.DisplayNameService;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** The board's "Rupe u smenama": today drawn shift by shift, the past as a list. */
@Service
@RequiredArgsConstructor
public class ShiftGapService {

    private static final int MAX_EARLIER_ROWS = 200;

    private final ShiftGapQueryRepository repository;
    private final DisplayNameService displayNames;

    @Transactional(readOnly = true)
    public Day day(LocalDate date) {
        List<EarlierGap> open = repository.findOpenOn(date);
        Map<Long, List<EarlierGap>> openByShift =
                open.stream().collect(Collectors.groupingBy(EarlierGap::workShiftId));

        var shifts = repository.findShifts(date, openByShift.keySet());
        List<Long> ids = shifts.stream().map(ShiftGapQueryRepository.ShiftHead::id).toList();
        Map<Long, List<ShiftSegment>> segments = repository.findSegments(ids).stream()
                .collect(Collectors.groupingBy(ShiftSegment::workShiftId));
        Map<Long, List<ShiftReview>> reviews = repository.findReviews(ids).stream()
                .collect(Collectors.groupingBy(ShiftReview::workShiftId));

        List<ShiftRow> rows = shifts.stream()
                .map(s -> new ShiftRow(s.id(), s.employeeId(), s.employeeRecordId(), s.employeeName(),
                        s.workDate(), s.shiftCode(), s.startAt(), s.endAt(),
                        segments.getOrDefault(s.id(), List.of()).stream().map(this::forViewer).toList(),
                        openByShift.getOrDefault(s.id(), List.of()).stream()
                                .map(g -> new Gap(g.startAt(), g.endAt(), g.minutes())).toList(),
                        reviews.getOrDefault(s.id(), List.of()).stream().map(ShiftReview::gap).toList()))
                .toList();
        return new Day(date, open.size(), rows);
    }

    @Transactional(readOnly = true)
    public Earlier earlier(LocalDate before, int limit) {
        int rows = Math.clamp(limit, 1, MAX_EARLIER_ROWS);
        return new Earlier(repository.countOpenBefore(before), repository.findOpenBefore(before, rows));
    }

    /**
     * Declares stretches of shifts reviewed. All or nothing: a stretch that no
     * longer lies inside a live shift means the reader's list is stale, and
     * silently skipping it would tell them it was done.
     */
    @Transactional
    public List<Long> review(List<ReviewItem> items, Long userId) {
        List<Long> ids = new ArrayList<>();
        for (ReviewItem item : items) {
            if (!item.endAt().isAfter(item.startAt())) {
                throw new IllegalArgumentException("Kraj rupe mora biti posle početka.");
            }
            Long id = repository.insertReview(item, userId);
            if (id == null) {
                throw new EntityNotFoundException(
                        "Smena je u međuvremenu izmenjena. Osvežite spisak pa pokušajte ponovo.");
            }
            ids.add(id);
        }
        return ids;
    }

    @Transactional
    public void withdraw(List<Long> reviewIds, Long userId) {
        repository.withdrawReviews(reviewIds, userId);
    }

    private Segment forViewer(ShiftSegment row) {
        Segment s = row.segment();
        return row.operationId() == null ? s
                : new Segment(s.kind(), displayNames.operationName(row.operationId(), s.label()),
                        s.startAt(), s.endAt());
    }
}
