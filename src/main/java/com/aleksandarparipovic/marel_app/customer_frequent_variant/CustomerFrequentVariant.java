package com.aleksandarparipovic.marel_app.customer_frequent_variant;

import com.aleksandarparipovic.marel_app.customer.Customer;
import com.aleksandarparipovic.marel_app.product.Product;
import com.aleksandarparipovic.marel_app.product_variant.ProductVariant;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.OffsetDateTime;

/**
 * A variant one customer often orders of one product, with the line note that
 * usually goes with it.
 *
 * <p>A PREFERENCE, not history. The order line keeps recording exactly what was
 * ordered; this row only lets the order form offer the usual answer the moment
 * the product is picked. That is why deleting one is allowed outright, and why
 * the database CASCADEs these rows away with their customer or product instead
 * of letting them block a delete the orders would have allowed.
 *
 * <p>One row per (customer, variant) — uq_cfv_customer_variant — and the note
 * lives on that row. Since V105 the variant is optional (a note-only habit,
 * at most one per product) and one row per product is PRIMARY: the order form
 * fills it in by itself. The composite FK (product_variant_id, product_id) makes
 * "the variant belongs to THIS product" a database fact, the V76/V78 pattern.
 */
@Entity
@Table(name = "customer_frequent_variants")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CustomerFrequentVariant {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "customer_id", nullable = false, updatable = false)
    private Customer customer;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "product_id", nullable = false, updatable = false)
    private Product product;

    /** NULL = a note-only habit for the product (V105). */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_variant_id", updatable = false)
    private ProductVariant productVariant;

    /**
     * The row the order form fills in by itself when the product is picked —
     * at most one per customer and product (uq_cfv_one_primary_per_product).
     */
    @Builder.Default
    @Column(name = "is_primary", nullable = false)
    private boolean primary = false;

    /** Prefill for the order line's note; the line keeps its own copy. */
    @Column(name = "note")
    private String note;

    @Column(name = "created_at", nullable = false, updatable = false, insertable = false)
    private OffsetDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", insertable = false)
    private OffsetDateTime updatedAt;
}
