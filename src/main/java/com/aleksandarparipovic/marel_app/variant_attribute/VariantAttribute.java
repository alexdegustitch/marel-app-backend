package com.aleksandarparipovic.marel_app.variant_attribute;

import com.aleksandarparipovic.marel_app.product.Product;
import com.aleksandarparipovic.marel_app.product_type.ProductType;
import jakarta.persistence.*;
import lombok.*;

import java.time.OffsetDateTime;

/**
 * What one product varies by in the WAY it is made: "Šraf", "Navrtka" (V114).
 *
 * <p>Deliberately NOT a {@code product_custom_attribute} and not a flag on one.
 * Those describe how a product looks on paper (cross-section, weight); these
 * define the combinations a product exists in, and operations bind to their
 * values. The owner's words: one set describes the LOOK, this one the WAY
 * (docs/specs/varijante-i-grupe-operacija-SPEC.md, odluka 1).
 *
 * <p>Soft-archived like families: {@code archive()} keeps every
 * variant and binding that references it meaningful, it only leaves the forms.
 */
@Entity
@Table(name = "variant_attributes")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class VariantAttribute {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /**
     * The product that varies by it. NULL only on what a retired type left
     * behind unused (V114); such a row is not shown and not found.
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_id")
    private Product product;

    /** Where the row came from. Kept for the way back to types, never written for a new one. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_type_id")
    private ProductType productType;

    /** "Šraf", "Navrtka" — unique per product, case-insensitively, among live ones. */
    @Column(name = "name", nullable = false, length = 100)
    private String name;

    /** true = every variant must pick a value for it; false = a variant may leave it out. */
    @Column(name = "is_required", nullable = false)
    @Builder.Default
    private Boolean required = true;

    @Column(name = "sort_order", nullable = false)
    @Builder.Default
    private Integer sortOrder = 0;

    @Column(name = "is_active", nullable = false)
    @Builder.Default
    private Boolean isActive = true;

    @Column(name = "created_at", nullable = false, updatable = false, insertable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", insertable = false)
    private OffsetDateTime updatedAt;

    @Column(name = "archived_at")
    private OffsetDateTime archivedAt;

    public boolean belongsTo(Long productId) {
        return product != null && product.getId().equals(productId);
    }

    public boolean isArchived() {
        return archivedAt != null;
    }

    public void archive() {
        this.isActive = false;
        this.archivedAt = OffsetDateTime.now();
    }

    public void restore() {
        this.isActive = true;
        this.archivedAt = null;
    }
}
