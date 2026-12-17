package com.aleksandarparipovic.marel_app.dashboard.board.dto;

import com.aleksandarparipovic.marel_app.dashboard.dto.AdminDashboardResponse.Block;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

/** Every open order and how it stands, plus what left lately. */
public record OrdersBoard(
        LocalDate today,
        /** How many production orders are open; {@code orders} may hold fewer. */
        long openTotal,
        List<OrderRow> orders,
        List<SampleRow> samples,
        int deliveredWindowDays,
        Block<DeliveredRow> delivered
) {

    /** Whether the order will make its deadline at the pace of the last week. */
    public enum Pace {
        /** No submitted razrada, so there is nothing to measure. */
        NO_SCOPE,
        /** Everything the razrada asks for is made. */
        DONE,
        /** There is no dated deadline. */
        NO_DEADLINE,
        /** Nobody worked on it in the last week, and it is not late yet. */
        IDLE,
        ON_TRACK,
        BEHIND
    }

    /** The latest razrada request of the order, whatever became of it. */
    public enum ScopeState { NONE, PENDING, IN_REVIEW, SUBMITTED, DECLINED }

    public record OrderRow(
            Long id,
            String code,
            String name,
            String customerName,
            LocalDate deadline,
            /** Negative when late; null without a dated deadline. */
            Long daysLeft,
            boolean highPriority,
            boolean mine,
            String ownerName,
            /** Null when there is no razrada to measure against. */
            BigDecimal percent,
            long donePieces,
            long requiredPieces,
            Pace pace,
            /** Pieces per working day over the last week. */
            long piecesPerDay,
            /** Pieces per working day needed to make the deadline; null when it cannot be said. */
            Long neededPerDay,
            LocalDate lastWorkedOn,
            long lastDayPieces,
            int lastDayWorkers,
            int lastDayOperations,
            ScopeState scopeState,
            OffsetDateTime scopeStateAt,
            int openTimeRequests,
            int notes,
            /** Operations recorded on the order that its razrada does not name. */
            int outOfScopeOperations
    ) {}

    public record SampleRow(
            Long id,
            String code,
            String name,
            String customerName,
            LocalDate deadline,
            Long daysLeft,
            boolean mine,
            String ownerName
    ) {}

    public record DeliveredRow(
            /** PRODUCTION or SAMPLE. */
            String kind,
            Long id,
            String code,
            String name,
            String customerName,
            OffsetDateTime deliveredAt,
            LocalDate deadline,
            /** Days after the deadline; negative when early, null when there was none. */
            Long daysLate
    ) {}

    /** A request the reader raised and somebody answered. */
    public record AnswerRow(
            /** MANUFACTURING_TIME or RAZRADA. */
            String kind,
            Long id,
            boolean declined,
            String title,
            Long productionOrderId,
            String productionOrderCode,
            Long sampleOrderId,
            String sampleOrderCode,
            String answeredByName,
            OffsetDateTime answeredAt,
            String note,
            Long resultManufacturingTimeId
    ) {}

    public record Answers(int windowDays, List<AnswerRow> rows) {}
}
