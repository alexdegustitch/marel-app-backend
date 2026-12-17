package com.aleksandarparipovic.marel_app.dashboard.board;

import com.aleksandarparipovic.marel_app.search.SearchRequest;
import com.aleksandarparipovic.marel_app.dashboard.board.OrdersBoardQueryRepository.LastDay;
import com.aleksandarparipovic.marel_app.dashboard.board.OrdersBoardQueryRepository.Owner;
import com.aleksandarparipovic.marel_app.dashboard.board.OrdersBoardQueryRepository.RecentWork;
import com.aleksandarparipovic.marel_app.dashboard.board.OrdersBoardQueryRepository.Scope;
import com.aleksandarparipovic.marel_app.dashboard.board.dto.OrdersBoard;
import com.aleksandarparipovic.marel_app.dashboard.board.dto.OrdersBoard.Answers;
import com.aleksandarparipovic.marel_app.dashboard.board.dto.OrdersBoard.OrderRow;
import com.aleksandarparipovic.marel_app.dashboard.board.dto.OrdersBoard.Pace;
import com.aleksandarparipovic.marel_app.dashboard.board.dto.OrdersBoard.ScopeState;
import com.aleksandarparipovic.marel_app.dashboard.dto.AdminDashboardResponse.Block;
import com.aleksandarparipovic.marel_app.production_order.ProductionOrderService;
import com.aleksandarparipovic.marel_app.production_order.dto.ProductionOrderCardRow;
import com.aleksandarparipovic.marel_app.production_order_progress.OrderProgressQueryRepository;
import com.aleksandarparipovic.marel_app.production_order_progress.OrderProgressService;
import com.aleksandarparipovic.marel_app.production_order_progress.dto.OrderProgressSummary;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The orders half of the control board, the same for everybody who reads orders.
 *
 * <p>Deadlines come from {@link ProductionOrderService} and progress from
 * {@link OrderProgressService}, so an order here and the same order on its own
 * page can never disagree about either.
 */
@Service
@RequiredArgsConstructor
public class OrdersBoardService {

    /** The page search's own ceiling, which the runway of the orders list uses too. */
    private static final int MAX_ORDERS = 200;
    private static final int MAX_OUT_OF_SCOPE_ROWS = 1000;
    private static final int DELIVERED_WINDOW_DAYS = 30;
    private static final int DELIVERED_ROWS = 30;
    private static final int ANSWERS_WINDOW_DAYS = 7;
    private static final int ANSWER_ROWS = 30;

    /** How much of the past says how fast an order is moving now. */
    private static final int PACE_WINDOW_DAYS = 7;

    private final ProductionOrderService productionOrderService;
    private final OrderProgressService orderProgressService;
    private final OrderProgressQueryRepository orderProgressQueryRepository;
    private final OrdersBoardQueryRepository repository;
    private final DayBoardQueryRepository calendar;

    @Transactional(readOnly = true)
    public OrdersBoard load(Long userId) {
        LocalDate today = LocalDate.now();
        Page<ProductionOrderCardRow> page = productionOrderService.searchAll(openByDeadline());
        List<Long> ids = page.getContent().stream().map(ProductionOrderCardRow::id).toList();

        Map<Long, OrderProgressSummary> progress = ids.isEmpty() ? Map.of() : orderProgressService.summaries(ids);
        Map<Long, Owner> owners = repository.findOwners(ids);
        Map<Long, RecentWork> recent = repository.findRecentWork(ids, today.minusDays(PACE_WINDOW_DAYS), today);
        Map<Long, LastDay> lastDays = repository.findLastDays(ids);
        Map<Long, Scope> scopes = repository.findScopes(ids);
        Map<Long, Integer> timeRequests = repository.countOpenTimeRequests(ids);
        Map<Long, Integer> notes = repository.countNotes(ids);
        Map<Long, Long> outOfScope = orderProgressQueryRepository
                .findOutOfScopeWorkAcrossOpenOrders(null, MAX_OUT_OF_SCOPE_ROWS).stream()
                .collect(Collectors.groupingBy(
                        OrderProgressQueryRepository.OrderMismatchProjection::getOrderId, Collectors.counting()));

        LocalDate lastDeadline = page.getContent().stream()
                .map(ProductionOrderCardRow::effectiveDeadlineDate)
                .filter(d -> d != null && d.isAfter(today))
                .max(LocalDate::compareTo).orElse(today);
        Set<LocalDate> workingDays = calendar.findWorkingDays(today.minusDays(PACE_WINDOW_DAYS), lastDeadline);

        List<OrderRow> rows = page.getContent().stream().map(order -> {
            Long id = order.id();
            OrderProgressSummary done = progress.get(id);
            LocalDate deadline = order.effectiveDeadlineDate();
            PaceReading pace = pace(today, deadline, done, recent.get(id), workingDays);
            LastDay last = lastDays.get(id);
            Scope scope = scopes.get(id);
            Owner owner = owners.get(id);
            return new OrderRow(id, order.code(), order.name(), order.customerName(),
                    deadline, deadline == null ? null : ChronoUnit.DAYS.between(today, deadline),
                    Boolean.TRUE.equals(order.isHighPriority()),
                    owner != null && owner.userId().equals(userId),
                    owner == null ? null : owner.fullName(),
                    percent(done), done == null ? 0 : done.donePieces(), done == null ? 0 : done.requiredPieces(),
                    pace.pace(), pace.perDay(), pace.needed(),
                    last == null ? null : last.day(), last == null ? 0 : last.pieces(),
                    last == null ? 0 : last.workers(), last == null ? 0 : last.operations(),
                    scope == null ? ScopeState.NONE : scope.state(), scope == null ? null : scope.at(),
                    timeRequests.getOrDefault(id, 0), notes.getOrDefault(id, 0),
                    outOfScope.getOrDefault(id, 0L).intValue());
        }).toList();

        OffsetDateTime since = OffsetDateTime.now().minusDays(DELIVERED_WINDOW_DAYS);
        return new OrdersBoard(today, page.getTotalElements(), rows,
                repository.findOpenSamples(today, userId, MAX_ORDERS),
                DELIVERED_WINDOW_DAYS,
                Block.of(repository.countDelivered(since), repository.findDelivered(since, DELIVERED_ROWS)));
    }

    @Transactional(readOnly = true)
    public Answers answers(Long userId) {
        return new Answers(ANSWERS_WINDOW_DAYS, repository.findAnswers(
                userId, OffsetDateTime.now().minusDays(ANSWERS_WINDOW_DAYS), ANSWER_ROWS));
    }

    record PaceReading(Pace pace, long perDay, Long needed) {}

    /**
     * Whether the order makes its deadline if the floor goes on as it did this
     * last week. An estimate and nothing else: it compares pieces of work (an
     * operation done on a piece counts once), so a hard operation left for last
     * is not seen. A late order needs everything that is left, at once.
     */
    static PaceReading pace(LocalDate today, LocalDate deadline, OrderProgressSummary progress,
                            RecentWork recent, Set<LocalDate> workingDays) {
        if (progress == null || !progress.scopeDefined() || progress.requiredPieces() <= 0) {
            return new PaceReading(Pace.NO_SCOPE, 0, null);
        }
        long perDay = perDay(today, recent, workingDays);
        long left = Math.max(0, progress.requiredPieces() - progress.donePieces());
        if (left == 0) {
            return new PaceReading(Pace.DONE, perDay, null);
        }
        if (deadline == null) {
            return new PaceReading(Pace.NO_DEADLINE, perDay, null);
        }
        boolean late = deadline.isBefore(today);
        long days = late ? 1 : Math.max(1, countBetween(today, deadline, workingDays));
        long needed = Math.ceilDiv(left, days);
        Pace pace = perDay >= needed ? Pace.ON_TRACK
                : perDay == 0 && !late ? Pace.IDLE
                : Pace.BEHIND;
        return new PaceReading(pace, perDay, needed);
    }

    /**
     * Counted from the first day with work, so an order started yesterday is not
     * averaged over a week. Today is unfinished and counts only when it is all there is.
     */
    private static long perDay(LocalDate today, RecentWork recent, Set<LocalDate> workingDays) {
        if (recent == null) {
            return 0;
        }
        if (recent.piecesBeforeToday() <= 0) {
            return recent.piecesToday();
        }
        return recent.piecesBeforeToday()
                / Math.max(1, countBetween(recent.firstDay(), today.minusDays(1), workingDays));
    }

    private static long countBetween(LocalDate from, LocalDate to, Set<LocalDate> workingDays) {
        return workingDays.stream().filter(d -> !d.isBefore(from) && !d.isAfter(to)).count();
    }

    private static BigDecimal percent(OrderProgressSummary done) {
        return done == null || !done.scopeDefined() ? null : done.percent();
    }

    private static SearchRequest openByDeadline() {
        SearchRequest.Pagination pagination = new SearchRequest.Pagination();
        pagination.setPage(0);
        pagination.setSize(MAX_ORDERS);
        SearchRequest.FilterField open = new SearchRequest.FilterField();
        open.setField("status");
        open.setOperator(SearchRequest.Operator.EQ);
        open.setValue("CREATED");
        SearchRequest.SortField byDeadline = new SearchRequest.SortField();
        byDeadline.setField("deliveryDeadline");
        byDeadline.setDirection(SearchRequest.Direction.ASC);
        SearchRequest request = new SearchRequest();
        request.setPagination(pagination);
        request.setFilters(new java.util.ArrayList<>(List.of(open)));
        request.setSort(new java.util.ArrayList<>(List.of(byDeadline)));
        return request;
    }
}
