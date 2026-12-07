package com.aleksandarparipovic.marel_app.product_substitute;

import com.aleksandarparipovic.marel_app.product.Product;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;
import java.time.OffsetDateTime;

/**
 * A second identity of a product (V88): an entry that differs from it only in
 * code and catalogue number while sharing every operation and norm. The
 * operations' product stays one row; the other codes live here under it, so
 * nothing downstream (norms, razrada, work, payroll, progress) is duplicated.
 *
 * <p>NOT the V76 variants (attribute combinations) and NOT the V82 line
 * substitution (another variant replacing a shortfall) — a substitute product
 * is the same product under another name and code.
 *
 * <p>Three independent gates decide whether it may go on a NEW order line:
 * {@code archivedAt} (gone from the catalogue), {@code isActive} (the manual
 * switch) and the {@code validFrom}/{@code validTo} window. Lines already
 * holding it keep holding it whatever happens to the gates.
 */
@Entity
@Table(name = "product_substitutes")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ProductSubstitute {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "product_id", nullable = false)
    private Product product;

    /** What the documents call this identity, e.g. the customer's own article name. */
    @Column(name = "name", nullable = false)
    private String name;

    /** Globally unique among live products and substitutes (both services hold the cross-table half). */
    @Column(name = "code")
    private String code;

    @Column(name = "catalog_number")
    private String catalogNumber;

    /** The manual switch: off = kept for history, not offered on new order lines. */
    @Column(name = "is_active", nullable = false)
    @Builder.Default
    private Boolean isActive = true;

    @Column(name = "valid_from")
    private LocalDate validFrom;

    @Column(name = "valid_to")
    private LocalDate validTo;

    @Column(name = "note")
    private String note;

    @Column(name = "created_at", nullable = false, updatable = false, insertable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", insertable = false)
    private OffsetDateTime updatedAt;

    @Column(name = "archived_at")
    private OffsetDateTime archivedAt;

    /** true only when the product's archiving cascaded here (trg_04/trg_05 pair). */
    @Column(name = "archived_by_product", nullable = false)
    @Builder.Default
    private Boolean archivedByProduct = false;

    public boolean isArchived() {
        return archivedAt != null;
    }

    /** Is {@code day} inside the validity window (missing bounds are open)? */
    public boolean validOn(LocalDate day) {
        return (validFrom == null || !day.isBefore(validFrom))
                && (validTo == null || !day.isAfter(validTo));
    }

    public void archive() {
        this.archivedAt = OffsetDateTime.now();
        this.archivedByProduct = false;
    }

    public void restore() {
        this.archivedAt = null;
        this.archivedByProduct = false;
    }
}
