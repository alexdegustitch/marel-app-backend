package com.aleksandarparipovic.marel_app.production_order;
import com.aleksandarparipovic.marel_app.customer.Customer;
import com.aleksandarparipovic.marel_app.user.User;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;
import java.time.OffsetDateTime;

@Entity
@Table(name = "production_orders")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ProductionOrder {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // User responsible for the order
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id")
    private User user;

    /**
     * The customer this order is for, when it is for one.
     *
     * <p>Null is a permanent, correct answer — internal trials, tooling and
     * stock runs are for nobody outside — so nothing here treats it as a gap
     * waiting to be filled.
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "customer_id")
    private Customer customer;

    @Column(name = "code", nullable = false)
    private String code;

    @Column(name = "name", nullable = false)
    private String name;

    @Column(name = "creation_date")
    private LocalDate creationDate;

    @Column(name = "order_date")
    private LocalDate orderDate;

    @Column(name = "delivery_deadline")
    private String deliveryDeadline;

    @Column(name = "testing_required", nullable = false)
    private Boolean testingRequired = false;

    @Column(name = "is_high_priority")
    private Boolean isHighPriority = false;

    @Column(name = "is_announced")
    private Boolean isAnnounced = false;

    @Column(name = "has_successive_deliveries")
    private Boolean hasSuccessiveDeliveries = false;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private ProductionOrderStatus status = ProductionOrderStatus.CREATED;

    /**
     * The order's progress as it stood when it closed (V78, SPEC odluka 16):
     * schemaVersion, calculatedAt and the whole {@code OrderProgress}, written
     * in the SAME transaction as the DELIVERED/CANCELLED status. Reads for a
     * closed order return this instead of recomputing, so a later catalogue
     * edit cannot rewrite history. NULL while the order is open.
     */
    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.JSON)
    @Column(name = "closed_progress_snapshot", columnDefinition = "jsonb")
    private com.fasterxml.jackson.databind.JsonNode closedProgressSnapshot;

    @Column(name = "note")
    private String note;

    @Column(name = "is_active", nullable = false)
    private Boolean isActive = true;

    /** When the order was called off; null for an order that never was. */
    @Column(name = "cancelled_at")
    private OffsetDateTime cancelledAt;

    /**
     * When the "all line items are done" notice went out; null until it does.
     * Written once by the morning reminder job — progress is computed at read
     * time and can move backwards, but an announcement cannot un-happen.
     */
    @Column(name = "completion_notified_at")
    private OffsetDateTime completionNotifiedAt;

    /** Who called it off — the signature under the cancellation. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "cancelled_by")
    private User cancelledBy;

    /**
     * When the order became DELIVERED; null while it is not. Its own column
     * because {@code updatedAt} moves on every later correction (V111).
     */
    @Column(name = "delivered_at")
    private OffsetDateTime deliveredAt;

    // DB managed timestamps
    @Column(name = "created_at", nullable = false, updatable = false, insertable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", insertable = false)
    private OffsetDateTime updatedAt;

    @Column(name = "archived_at", insertable = false)
    private OffsetDateTime archivedAt;
}
