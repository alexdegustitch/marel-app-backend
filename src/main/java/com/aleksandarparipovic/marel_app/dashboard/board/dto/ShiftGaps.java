package com.aleksandarparipovic.marel_app.dashboard.board.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

/** The holes in the entry: shift time nobody has said anything about. */
public final class ShiftGaps {

    private ShiftGaps() {
    }

    public enum SegmentKind { WORK, BREAK, ABSENCE }

    /** A stretch of the shift somebody entered. */
    public record Segment(SegmentKind kind, String label, OffsetDateTime startAt, OffsetDateTime endAt) {}

    public record Gap(OffsetDateTime startAt, OffsetDateTime endAt, int minutes) {}

    public record ReviewedGap(Long reviewId, OffsetDateTime startAt, OffsetDateTime endAt,
                              String reviewedByName, OffsetDateTime reviewedAt) {}

    /** One shift, drawn whole: what was entered, and where the holes are. */
    public record ShiftRow(
            Long workShiftId,
            Long employeeId,
            /** The karton the shift lives in; null only for a shift without one. */
            Long employeeRecordId,
            String employeeName,
            LocalDate workDate,
            String shiftCode,
            OffsetDateTime startAt,
            OffsetDateTime endAt,
            List<Segment> segments,
            List<Gap> gaps,
            List<ReviewedGap> reviewed
    ) {}

    /** The shifts of one day that hold a hole, open or already reviewed. */
    public record Day(LocalDate date, int openGaps, List<ShiftRow> shifts) {}

    /** One hole from an earlier day. */
    public record EarlierGap(
            Long workShiftId,
            Long employeeId,
            Long employeeRecordId,
            String employeeName,
            LocalDate workDate,
            String shiftCode,
            OffsetDateTime startAt,
            OffsetDateTime endAt,
            int minutes,
            /** The hole is the whole shift: nothing was entered at all. */
            boolean wholeShift
    ) {}

    public record Earlier(long total, List<EarlierGap> rows) {}

    public record ReviewItem(
            @NotNull(message = "Smena je obavezna.") Long workShiftId,
            @NotNull(message = "Početak je obavezan.") OffsetDateTime startAt,
            @NotNull(message = "Kraj je obavezan.") OffsetDateTime endAt
    ) {}

    public record ReviewRequest(
            @NotEmpty(message = "Izaberite bar jednu rupu.")
            @Size(max = 200, message = "Najviše 200 rupa odjednom.")
            List<@Valid ReviewItem> gaps
    ) {}

    public record ReviewResponse(List<Long> reviewIds) {}
}
