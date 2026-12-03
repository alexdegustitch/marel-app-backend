package com.aleksandarparipovic.marel_app.production_order;

import com.aleksandarparipovic.marel_app.common.ConflictException;
import com.aleksandarparipovic.marel_app.production_order.dto.OutOfScopeLogRow;
import com.aleksandarparipovic.marel_app.production_order.dto.WorkReassignRequest;
import com.aleksandarparipovic.marel_app.production_order.dto.WorkReassignResult;
import com.aleksandarparipovic.marel_app.production_order.repository.ProductionOrderRepository;
import com.aleksandarparipovic.marel_app.work_log.WorkLog;
import com.aleksandarparipovic.marel_app.work_log.repository.WorkLogRepository;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * The actions behind an order's "evidentirano van razrade" rows: showing which
 * work logs make a row up, and moving logs onto the order they belong to.
 *
 * <p>Lives with the production order, not with the karton, because that is what
 * the action IS — tidying which order the work counts toward. The order a log
 * points at plays no part in pay or performance (confirmed: payroll reads the
 * category, norm and times, never the order), so a move recalculates nothing;
 * both orders' progress changes by itself because progress is computed from the
 * logs at read time. The karton stays otherwise untouched, and the existing
 * work_logs audit trigger records every move.
 */
@Service
@RequiredArgsConstructor
public class OrderMismatchService {

    /** The drill-down shows the logs of ONE operation on ONE order — this only guards the absurd. */
    private static final int LOG_ROWS = 500;

    private final WorkLogRepository workLogRepository;
    private final ProductionOrderRepository productionOrderRepository;

    /** The work logs behind one "van razrade" row, newest first. */
    @Transactional(readOnly = true)
    public List<OutOfScopeLogRow> logsFor(Long orderId, Long operationId) {
        return workLogRepository.findWorkForOrderAndOperation(orderId, operationId, LOG_ROWS)
                .stream()
                .map(row -> new OutOfScopeLogRow(
                        row.getWorkLogId(),
                        row.getEmployeeId(),
                        row.getEmployeeName(),
                        row.getWorkDate(),
                        row.getStartAt(),
                        row.getEndAt(),
                        row.getDurationMin(),
                        row.getQuantity(),
                        row.getScrap()))
                .toList();
    }

    /**
     * Moves the named logs from {@code orderId} onto the target order.
     *
     * <p>Both orders must be OPEN: a closed order's progress is a frozen
     * snapshot, and work moved in or out afterwards would contradict it. Every
     * log must be live and actually belong to the addressed order — a stale
     * screen must not move somebody else's entries.
     */
    @Transactional
    public WorkReassignResult reassign(Long orderId, WorkReassignRequest request) {
        if (orderId.equals(request.targetOrderId())) {
            throw new ConflictException("Rad je već na ovom nalogu.");
        }

        ProductionOrder source = requireOpenOrder(orderId);
        ProductionOrder target = requireOpenOrder(request.targetOrderId());

        List<WorkLog> logs = workLogRepository.findAllById(request.workLogIds());
        if (logs.size() != request.workLogIds().size()) {
            throw new EntityNotFoundException("Neki od izabranih unosa rada više ne postoje — osveži prikaz.");
        }

        long movedPieces = 0;
        for (WorkLog log : logs) {
            if (!Boolean.TRUE.equals(log.getIsActive()) || log.getArchivedAt() != null) {
                throw new ConflictException("Neki od izabranih unosa rada su u međuvremenu povučeni — osveži prikaz.");
            }
            if (log.getProductionOrder() == null
                    || !log.getProductionOrder().getId().equals(source.getId())) {
                throw new ConflictException("Neki od izabranih unosa rada ne pripadaju ovom nalogu — osveži prikaz.");
            }
            log.setProductionOrder(target);
            movedPieces += log.getQuantity() == null ? 0 : log.getQuantity();
        }
        workLogRepository.saveAll(logs);

        return new WorkReassignResult(logs.size(), movedPieces, target.getId(), target.getCode());
    }

    private ProductionOrder requireOpenOrder(Long id) {
        ProductionOrder order = productionOrderRepository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Proizvodni nalog nije pronađen (id=" + id + ")"));
        if (order.getStatus() != ProductionOrderStatus.CREATED) {
            throw new ConflictException("Nalog „" + order.getCode() + "“ je zatvoren — rad može da se premešta samo između otvorenih naloga.");
        }
        return order;
    }
}
