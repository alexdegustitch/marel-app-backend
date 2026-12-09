package com.aleksandarparipovic.marel_app.production_order_scope_request;

import com.aleksandarparipovic.marel_app.production_order_line_item.ProductionOrderLineItem;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * One production-order line a scope request covers.
 *
 * <p>A request for a single line has exactly one of these; a request for the
 * whole order has one per active line. Storing both the same way is what lets
 * the completion modal, the response and the workflow have one shape instead of
 * two.
 */
@Entity
@Table(name = "production_order_scope_request_items")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ProductionOrderScopeRequestItem {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "request_id", nullable = false)
    private ProductionOrderScopeRequest request;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "production_order_line_item_id", nullable = false, updatable = false)
    private ProductionOrderLineItem lineItem;

    /**
     * What the REQUESTER wrote about this line.
     *
     * <p>Prefilled from the line's own notes and then edited freely, so it is
     * stored here rather than read back from the line: the request has to keep
     * saying what was asked even after the order's notes are changed.
     */
    @Column(name = "note", length = 2000)
    private String note;

    /** The line's position in the order, copied so the answer reads in its order. */
    @Column(name = "line_order", nullable = false)
    @Builder.Default
    private Integer lineOrder = 1;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false, insertable = false)
    private OffsetDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", insertable = false)
    private OffsetDateTime updatedAt;

    /**
     * The decided scope of this line. Empty until the processor saves; replaced
     * wholesale on every save, which is why it is orphan-removed.
     */
    @OneToMany(mappedBy = "item", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("lineOrder asc, id asc")
    @Builder.Default
    private List<ProductionOrderScopeRequestOperation> operations = new ArrayList<>();

    /**
     * Replaces the previous answer for this line with a new one.
     *
     * <p>Written as a DELTA, not clear-and-add: Hibernate flushes the INSERTs
     * before the orphan DELETEs, so re-saving an operation the line already
     * holds (draft, then "Predaj") would insert a second row for it and break
     * {@code uq_po_scope_request_operations_item_operation}. A row for an
     * operation already here is updated in place; the rest are removed or added.
     */
    public void replaceOperations(List<ProductionOrderScopeRequestOperation> replacements) {
        Map<Long, ProductionOrderScopeRequestOperation> existing = new HashMap<>();
        for (ProductionOrderScopeRequestOperation row : this.operations) {
            existing.putIfAbsent(row.getOperation().getId(), row);
        }

        List<ProductionOrderScopeRequestOperation> next = new ArrayList<>();
        for (ProductionOrderScopeRequestOperation replacement : replacements) {
            ProductionOrderScopeRequestOperation kept = existing.remove(replacement.getOperation().getId());
            if (kept == null) {
                replacement.setItem(this);
                next.add(replacement);
                continue;
            }
            kept.setOperationName(replacement.getOperationName());
            kept.setNeeded(replacement.getNeeded());
            kept.setUnitsPerProductSnapshot(replacement.getUnitsPerProductSnapshot());
            kept.setUnitsPerProductValue(replacement.getUnitsPerProductValue());
            kept.setLineOrder(replacement.getLineOrder());
            next.add(kept);
        }

        // Same collection instance: orphanRemoval tracks it, a new list would not be.
        this.operations.retainAll(next);
        for (ProductionOrderScopeRequestOperation row : next) {
            if (!this.operations.contains(row)) {
                this.operations.add(row);
            }
        }
    }
}
