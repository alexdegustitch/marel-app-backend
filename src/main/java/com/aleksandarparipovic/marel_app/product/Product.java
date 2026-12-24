package com.aleksandarparipovic.marel_app.product;

import com.aleksandarparipovic.marel_app.operation.Operation;
import com.aleksandarparipovic.marel_app.product_family.ProductFamily;
import com.aleksandarparipovic.marel_app.product_type.ProductType;
import jakarta.persistence.*;
import lombok.*;

import java.time.OffsetDateTime;
import java.util.HashSet;
import java.util.Set;

@Entity
@Table(name = "products")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Product {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "product_name", nullable = false)
    private String productName;

    @Column(name = "product_code")
    private String productCode;

    @Column(name = "description")
    private String description;

    /**
     * V113 — the family the product belongs to, directly. NULL for internal
     * products and for old ones nobody has placed yet.
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "family_id")
    private ProductFamily family;

    /**
     * V113 — the first half of the "Kod" people read ("CESp/CNT"); the subtype
     * is the second. Not {@link #productCode}, the legacy šifra.
     */
    @Column(name = "base_code", length = 50)
    private String baseCode;

    /** What it is made and tested to; free text. */
    @Column(name = "standard")
    private String standard;

    @Column(name = "note")
    private String note;

    /**
     * V113 — a free label related products share, for sorting them together.
     * NULL means "its own name" ({@link #groupName()}); that is never stored,
     * so it follows a rename.
     */
    @Column(name = "product_group")
    private String productGroup;

    /**
     * The catalogue type this product belongs to, when it belongs to one. The
     * level is being retired (V113): family and code are the product's own now,
     * and the type only still owns the attributes its variants are built from.
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_type_id")
    private ProductType productType;

    /** The catalogue number (e.g. 390010). Unique among products that carry one. */
    @Column(name = "catalog_number", length = 50)
    private String catalogNumber;

    /** The discriminator inside the code (CBM 95 → 95). A label, not a hierarchy level. */
    @Column(name = "subtype", length = 50)
    private String subtype;

    /** Free-text person responsible for the product. Optional. */
    @Column(name = "supervisor_name")
    private String supervisorName;

    /**
     * An INTERNI proizvod — a holder for internal work (Higijena and the like)
     * logged on kartoni. Never allowed on an order line item; order pickers
     * filter it out, the karton keeps it.
     */
    @Column(name = "is_virtual", nullable = false)
    private boolean virtual = false;

    @Column(name = "is_active", nullable = false)
    private boolean active = true;

    @OneToMany(mappedBy = "product", fetch = FetchType.LAZY)
    @Builder.Default
    private Set<Operation> operations = new HashSet<>();

    @Column(name = "created_at", updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at")
    private OffsetDateTime updatedAt;

    @Column(name = "archived_at")
    private OffsetDateTime archivedAt;

    @PrePersist
    void onCreate() {
        this.createdAt = OffsetDateTime.now();
    }

    /**
     * A product placed in a type stands in that type's family under its code —
     * the two may never tell different stories. Taking the type away leaves both.
     */
    public void setProductType(ProductType productType) {
        this.productType = productType;
        if (productType != null) {
            this.family = productType.getFamily();
            this.baseCode = productType.getCode();
        }
    }

    /** The group it sorts under: the shared label, else its own name. */
    public String groupName() {
        return productGroup != null ? productGroup : productName;
    }

    public boolean isArchived() {
        return archivedAt != null;
    }

    public void archive() {
        this.active = false;
        this.archivedAt = OffsetDateTime.now();
    }

    public void reactivate() {
        this.active = true;
        this.archivedAt = null;
    }
}
