package com.aleksandarparipovic.marel_app.production_order_line_item;

import com.aleksandarparipovic.marel_app.product.Product;
import com.aleksandarparipovic.marel_app.production_order.ProductionOrder;
import jakarta.persistence.*;
import lombok.*;

import java.time.OffsetDateTime;

@Entity
@Table(name = "production_order_line_items")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ProductionOrderLineItem {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "production_order_id", nullable = false)
    private ProductionOrder productionOrder;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "product_id", nullable = false)
    private Product product;

    /**
     * Which variant this line orders (V78). NULL = a product without variants.
     * The composite FK proves the variant belongs to this line's product; the
     * service makes it REQUIRED once the product has live variants. A different
     * variant is a different line; the same variant may repeat freely.
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_variant_id")
    private com.aleksandarparipovic.marel_app.product_variant.ProductVariant productVariant;

    /**
     * Which IDENTITY of the product this line orders (V88): NULL = the main
     * product itself; set = that substitute's name/code/catalogue number go on
     * the documents. The composite FK proves it belongs to this line's product.
     * Everything downstream (razrada, progress, work) keys on the product and
     * ignores this — that is the whole point of substitutes.
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_substitute_id")
    private com.aleksandarparipovic.marel_app.product_substitute.ProductSubstitute productSubstitute;

    @Column(name = "quantity", nullable = false)
    private Integer quantity;

    @Column(name = "product_description")
    private String productDescription;

    @Column(name = "line_order", nullable = false)
    private Integer lineOrder = 1;

    @Column(name = "note")
    private String note;

    @Column(name = "is_active", nullable = false)
    private Boolean isActive = true;

    /**
     * V82: the customer accepts any other variant of this product on this line
     * when the ordered one cannot be finished in time. Per line, set by the
     * order form; no customer-level default.
     */
    @Column(name = "substitution_allowed", nullable = false)
    private Boolean substitutionAllowed = false;

    /**
     * V82: set on a line CREATED BY a substitution — the line whose remainder
     * this line carries in another variant. The original stays active with its
     * quantity reduced in place, so its id (and the razrada submitted against
     * it) survives.
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "substituted_from_line_item_id")
    private ProductionOrderLineItem substitutedFrom;

    @Column(name = "substituted_at")
    private OffsetDateTime substitutedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "substituted_by")
    private com.aleksandarparipovic.marel_app.user.User substitutedBy;

    @Column(name = "substitution_note")
    private String substitutionNote;

    @Column(name = "created_at", nullable = false, updatable = false, insertable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", insertable = false)
    private OffsetDateTime updatedAt;

    @Column(name = "archived_at", insertable = false)
    private OffsetDateTime archivedAt;
}
