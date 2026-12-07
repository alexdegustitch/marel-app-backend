package com.aleksandarparipovic.marel_app.production_order_progress;

import com.aleksandarparipovic.marel_app.display_name.DisplayNameService;
import com.aleksandarparipovic.marel_app.production_order_progress.dto.OperationOutputRow;
import com.aleksandarparipovic.marel_app.production_order_progress.dto.OperationProgress;
import com.aleksandarparipovic.marel_app.production_order_progress.dto.OperationRef;
import com.aleksandarparipovic.marel_app.production_order_progress.dto.OperationRefRow;
import com.aleksandarparipovic.marel_app.production_order_progress.dto.OperationRequirementRow;
import com.aleksandarparipovic.marel_app.production_order_progress.dto.OrderProgress;
import com.aleksandarparipovic.marel_app.production_order_progress.dto.OrderProgressSummary;
import com.aleksandarparipovic.marel_app.production_order_progress.dto.OutOfScopeWork;
import com.aleksandarparipovic.marel_app.production_order_progress.dto.ProductProgress;
import com.aleksandarparipovic.marel_app.production_order_progress.dto.ScopeRequirementRow;
import com.aleksandarparipovic.marel_app.production_order_progress.dto.UnscopedLineCountRow;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * How much of a production order is done.
 *
 * <p>Computed when it is asked for, from the work logs themselves, rather than
 * kept as a counter somebody has to remember to update. A work log can be
 * created, have its quantity, its operation or its order changed, be withdrawn,
 * be restored, and be deleted outright by the yearly purge — which runs raw SQL
 * and never passes through a service. A counter would have to be right on every
 * one of those paths, and a wrong one could never be noticed, because there
 * would be nothing left to compare it against. A sum cannot be stale.
 *
 * <p>What makes that affordable is the index, not the arithmetic: see
 * {@link OrderProgressQueryRepository} and migration V33 for the measurements.
 * If the day ever comes when the sum is too slow, everything that reads it goes
 * through {@link #forOrders(Collection)}, so the source can be replaced without
 * touching a caller.
 */
@Service
@RequiredArgsConstructor
public class OrderProgressService {

    private final OrderProgressQueryRepository repository;
    private final com.aleksandarparipovic.marel_app.production_order.repository.ProductionOrderRepository orderRepository;
    private final ClosedOrderProgressStore snapshotStore;
    private final DisplayNameService displayNameService;

    /** One order, fully broken down. Never null: an unknown order has no scope. */
    @Transactional(readOnly = true)
    public OrderProgress forOrder(Long orderId) {
        if (orderId == null) {
            throw new IllegalArgumentException("Nalog je obavezan.");
        }
        return forOrders(List.of(orderId)).get(orderId);
    }

    /**
     * Several orders at once — what a list of order cards needs.
     *
     * <p>Five queries whatever the number of orders, never one per order.
     *
     * <p><b>Closed orders answer from their snapshot</b> (SPEC odluka 16): a
     * DELIVERED or CANCELLED order returns the figure written when it closed,
     * so a later catalogue edit cannot rewrite its history. A closed order
     * from before V78 has no snapshot yet — it is computed here once and the
     * result is written back (lazy backfill, same code, same structure).
     */
    @Transactional
    public Map<Long, OrderProgress> forOrders(Collection<Long> orderIds) {
        Set<Long> ids = new java.util.LinkedHashSet<>();
        for (Long id : orderIds) {
            if (id != null) ids.add(id);
        }
        if (ids.isEmpty()) {
            return Map.of();
        }

        Map<Long, OrderProgress> fromSnapshots = new HashMap<>();
        List<com.aleksandarparipovic.marel_app.production_order.ProductionOrder> closedWithoutSnapshot =
                new java.util.ArrayList<>();
        for (var order : orderRepository.findAllById(ids)) {
            if (order.getStatus() == com.aleksandarparipovic.marel_app.production_order.ProductionOrderStatus.CREATED) {
                continue;
            }
            OrderProgress stored = snapshotStore.read(order.getClosedProgressSnapshot());
            if (stored != null) {
                fromSnapshots.put(order.getId(), stored);
            } else {
                closedWithoutSnapshot.add(order);
            }
        }

        Set<Long> toCompute = new java.util.LinkedHashSet<>(ids);
        toCompute.removeAll(fromSnapshots.keySet());

        Map<Long, OrderProgress> computed = toCompute.isEmpty() ? Map.of() : compute(toCompute);

        // Lazy backfill: a closed order computed once writes what it computed,
        // in THIS transaction, and never computes again.
        for (var order : closedWithoutSnapshot) {
            OrderProgress progress = computed.get(order.getId());
            if (progress != null) {
                order.setClosedProgressSnapshot(snapshotStore.envelope(progress));
                orderRepository.save(order);
            }
        }

        Map<Long, OrderProgress> result = new LinkedHashMap<>();
        for (Long id : ids) {
            OrderProgress progress = fromSnapshots.get(id);
            // Renamed HERE, at the door: the snapshot written above and the one
            // read back both keep the standard names, and only what is served
            // carries the viewer's own.
            result.put(id, withViewerNames(progress != null ? progress : computed.get(id)));
        }
        return result;
    }

    /** The same progress, with the names the viewer's role keeps for itself. */
    private OrderProgress withViewerNames(OrderProgress progress) {
        if (progress == null || (progress.products().isEmpty() && progress.outOfScope().isEmpty())) {
            return progress;
        }
        List<ProductProgress> products = progress.products().stream()
                .map(this::withViewerNames)
                .toList();
        List<OutOfScopeWork> outOfScope = progress.outOfScope().stream()
                .map(stray -> new OutOfScopeWork(
                        stray.operationId(),
                        displayNameService.operationName(stray.operationId(), stray.operationName()),
                        stray.productId(),
                        displayNameService.productName(stray.productId(), stray.productName()),
                        stray.donePieces()))
                .toList();
        return new OrderProgress(
                progress.orderId(),
                progress.scopeDefined(),
                progress.linesWithScope(),
                progress.linesWithoutScope(),
                progress.requiredPieces(),
                progress.donePieces(),
                progress.recordedPieces(),
                progress.scrapPieces(),
                progress.percent(),
                products,
                outOfScope);
    }

    private ProductProgress withViewerNames(ProductProgress product) {
        // A grouped row shows the GROUP's name over a representative member's
        // id; an override kept for that member must not rename the group.
        Map<Long, String> renamed = new LinkedHashMap<>();
        List<OperationProgress> operations = product.operations().stream()
                .map(operation -> {
                    String name = operation.operationGroupId() != null
                            ? operation.operationName()
                            : displayNameService.operationName(operation.operationId(), operation.operationName());
                    renamed.put(operation.operationId(), name);
                    return new OperationProgress(
                            operation.operationId(),
                            name,
                            operation.operationGroupId(),
                            operation.operationGroupName(),
                            operation.unitsPerProduct(),
                            operation.requiredPieces(),
                            operation.donePieces(),
                            operation.scrapPieces());
                })
                .toList();
        return new ProductProgress(
                product.productId(),
                displayNameService.productName(product.productId(), product.productName()),
                product.lineItemIds(),
                product.requiredProducts(),
                product.wholeProductsDone(),
                product.wholeProductsDoneMax(),
                product.percent(),
                product.percentMax(),
                product.bottleneckOperationId(),
                renamed.getOrDefault(product.bottleneckOperationId(), product.bottleneckOperationName()),
                operations,
                product.lines());
    }

    private Map<Long, OrderProgress> compute(Set<Long> ids) {
        List<ScopeRequirementRow> requirements = repository.findRequirements(ids);
        List<OperationOutputRow> output = repository.findOutput(ids);

        Map<Long, Integer> linesWithoutScope = new HashMap<>();
        for (UnscopedLineCountRow row : repository.countLinesWithoutScope(ids)) {
            linesWithoutScope.put(row.getOrderId(), row.getLineCount() == null ? 0 : row.getLineCount().intValue());
        }

        Map<Long, com.aleksandarparipovic.marel_app.production_order_progress.dto.OperationKey> keys =
                operationKeys(requirements, output);

        return OrderProgressCalculator.calculate(
                requirements, output,
                keys,
                strayOperations(requirements, output),
                linesWithoutScope, ids,
                dependencyTriggers(keys));
    }

    /**
     * V89 — okidači svake viđene USLOVNE operacije. Fetched only when some seen
     * operation is conditional at all, so the common order pays nothing.
     */
    private Map<Long, List<Long>> dependencyTriggers(
            Map<Long, com.aleksandarparipovic.marel_app.production_order_progress.dto.OperationKey> keys) {
        Set<Long> conditionalIds = new HashSet<>();
        keys.forEach((operationId, key) -> {
            if (key.conditional()) {
                conditionalIds.add(operationId);
            }
        });
        if (conditionalIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, List<Long>> triggers = new HashMap<>();
        for (var pair : repository.findDependencyPairs(conditionalIds)) {
            triggers.computeIfAbsent(pair.getConditionalOperationId(), k -> new java.util.ArrayList<>())
                    .add(pair.getTriggerOperationId());
        }
        return triggers;
    }

    /**
     * Each seen operation's aggregation key — COALESCE(group, operation), the
     * V77 rule that makes interchangeable machines pool their work. Fetched
     * for the handful of ids the answer mentions so the work-log sum itself
     * stays index-only.
     */
    private Map<Long, com.aleksandarparipovic.marel_app.production_order_progress.dto.OperationKey> operationKeys(
            List<ScopeRequirementRow> requirements, List<OperationOutputRow> output) {
        Set<Long> operationIds = new HashSet<>();
        for (ScopeRequirementRow row : requirements) {
            operationIds.add(row.getOperationId());
        }
        for (OperationOutputRow row : output) {
            if (row.getOperationId() != null) {
                operationIds.add(row.getOperationId());
            }
        }
        operationIds.remove(null);
        if (operationIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, com.aleksandarparipovic.marel_app.production_order_progress.dto.OperationKey> keys = new HashMap<>();
        for (var row : repository.findOperationKeys(operationIds)) {
            keys.put(row.getOperationId(),
                    new com.aleksandarparipovic.marel_app.production_order_progress.dto.OperationKey(
                            row.getOperationGroupId(), row.getOperationGroupName(),
                            Boolean.TRUE.equals(row.getConditional())));
        }
        return keys;
    }

    /**
     * The envelope a closing order writes, computed FRESH inside the closing
     * transaction (the snapshot in the table is still null there).
     */
    @Transactional
    public com.fasterxml.jackson.databind.JsonNode closingSnapshot(Long orderId) {
        OrderProgress progress = compute(new java.util.LinkedHashSet<>(List.of(orderId))).get(orderId);
        return snapshotStore.envelope(progress);
    }

    /** The compact figure a card or a table row shows. */
    @Transactional(readOnly = true)
    public Map<Long, OrderProgressSummary> summaries(Collection<Long> orderIds) {
        Map<Long, OrderProgressSummary> summaries = new LinkedHashMap<>();
        forOrders(orderIds).forEach((id, progress) -> summaries.put(id, OrderProgressSummary.of(progress)));
        return summaries;
    }

    /**
     * What every order's agreed scope asks of one operation.
     *
     * <p>For the operation detail page, which asks the question the other way
     * round: it holds an operation and wants each order's requirement for it.
     * Orders with no agreed scope are simply absent, so the caller can fall back
     * to the catalogue and say which of the two it used.
     */
    @Transactional(readOnly = true)
    public Map<Long, Long> agreedRequirementForOperation(Long operationId) {
        if (operationId == null) {
            return Map.of();
        }
        Map<Long, Long> required = new LinkedHashMap<>();
        for (OperationRequirementRow row : repository.findRequiredPiecesForOperation(operationId)) {
            if (row.getRequiredPieces() != null) {
                required.put(row.getOrderId(), row.getRequiredPieces());
            }
        }
        return required;
    }

    /**
     * Names for the operations that were worked but are not in any of these
     * orders' scopes.
     *
     * <p>Looked up only for the strays rather than for everything worked: the
     * ones inside the scope already carry their agreed name, which is the
     * snapshot the order settled on and not whatever the catalogue says today.
     */
    private Map<Long, OperationRef> strayOperations(
            List<ScopeRequirementRow> requirements, List<OperationOutputRow> output) {

        Set<Long> inScope = new HashSet<>();
        for (ScopeRequirementRow row : requirements) {
            inScope.add(row.getOperationId());
        }
        Set<Long> strays = new HashSet<>();
        for (OperationOutputRow row : output) {
            if (row.getOperationId() != null
                    && !inScope.contains(row.getOperationId())
                    && row.getDonePieces() != null
                    && row.getDonePieces() > 0) {
                strays.add(row.getOperationId());
            }
        }
        if (strays.isEmpty()) {
            return Map.of();
        }

        Map<Long, OperationRef> refs = new HashMap<>();
        for (OperationRefRow row : repository.findOperationRefs(strays)) {
            refs.put(row.getOperationId(), new OperationRef(
                    row.getOperationId(), row.getOperationName(), row.getProductId(), row.getProductName()));
        }
        return refs;
    }
}
