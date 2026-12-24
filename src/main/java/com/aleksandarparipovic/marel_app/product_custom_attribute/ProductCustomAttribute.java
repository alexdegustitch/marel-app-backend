package com.aleksandarparipovic.marel_app.product_custom_attribute;

import com.aleksandarparipovic.marel_app.product.Product;
import jakarta.persistence.*;
import lombok.*;

import java.time.OffsetDateTime;

/**
 * One line of a product's technical data: "Sertifikat: EN 50483-4",
 * "Masa: 120 g".
 *
 * <p>NOT a variant attribute (operations bind to
 * those). Free text with an optional unit and value; no attribute is mandatory,
 * and a missing value draws as "—". A wrong row is deleted outright — the audit
 * log keeps the history, so there is no archived_at.
 */
@Entity
@Table(name = "product_custom_attributes")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ProductCustomAttribute {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "product_id", nullable = false)
    private Product product;

    @Column(name = "name", nullable = false)
    private String name;

    @Column(name = "unit")
    private String unit;

    @Column(name = "value")
    private String value;

    @Column(name = "sort_order", nullable = false)
    @Builder.Default
    private Integer sortOrder = 0;

    @Column(name = "created_at", nullable = false, updatable = false, insertable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", insertable = false)
    private OffsetDateTime updatedAt;
}
