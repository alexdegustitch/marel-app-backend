package com.aleksandarparipovic.marel_app.product_operation_template;

import com.aleksandarparipovic.marel_app.product.Product;
import com.aleksandarparipovic.marel_app.work_code.WorkCodeCategory;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * One template operation of a product (V115) — a blueprint, never a live operation.
 *
 * <p>Norms, payroll, work orders and analytics read {@code operations} and never
 * this table. An operation made from a template is an independent snapshot; the
 * norm here is a suggestion, without a date or a version history.
 */
@Entity
@Table(name = "product_operation_templates")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ProductOperationTemplate {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "product_id", nullable = false)
    private Product product;

    /** With attribute placeholders: "Montaža {Navrtka} navrtke". Unique per product, case-insensitively. */
    @Column(name = "op_name", nullable = false, length = 255)
    private String opName;

    @Column(name = "description")
    private String description;

    @Column(name = "default_min_norm")
    private Integer defaultMinNorm;

    @Column(name = "default_max_norm")
    private Integer defaultMaxNorm;

    @Column(name = "default_units_per_product")
    private Integer defaultUnitsPerProduct;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "work_code_category_id")
    private WorkCodeCategory workCodeCategory;

    @Column(name = "norm_required", nullable = false)
    @Builder.Default
    private Boolean normRequired = true;

    @Column(name = "sort_order", nullable = false)
    @Builder.Default
    private Integer sortOrder = 0;

    /** Interchangeable machines: templates of one product sharing this name are one job. */
    @Column(name = "group_name", length = 255)
    private String groupName;

    /** The member the live group starts with as its default. At most one per (product, group). */
    @Column(name = "is_group_default", nullable = false)
    @Builder.Default
    private Boolean groupDefault = false;

    /** true ⇔ {@link #dependsOn} is not empty. The service keeps it, nobody sets it by hand. */
    @Column(name = "is_conditional", nullable = false)
    @Builder.Default
    private Boolean conditional = false;

    /** The attributes that determine the operation, without values. */
    @OneToMany(mappedBy = "operation", cascade = CascadeType.ALL, orphanRemoval = true)
    @Builder.Default
    private List<ProductOperationTemplateBindingAttribute> bindingAttributes = new ArrayList<>();

    /** What this CONDITIONAL template waits on. */
    @OneToMany(mappedBy = "requiredOperation", cascade = CascadeType.ALL, orphanRemoval = true)
    @Builder.Default
    private List<ProductOperationTemplateDependency> dependsOn = new ArrayList<>();

    @Column(name = "is_active", nullable = false)
    @Builder.Default
    private Boolean isActive = true;

    @Column(name = "archived_at")
    private OffsetDateTime archivedAt;

    @Column(name = "created_at", nullable = false, updatable = false, insertable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false, insertable = false)
    private OffsetDateTime updatedAt;
}
