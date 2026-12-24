package com.aleksandarparipovic.marel_app.product_operation_template;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.OffsetDateTime;
import java.util.Locale;

/**
 * {@code requiredOperation} (the conditional one) goes only with its trigger: one
 * template, or a whole template group. Exactly one of the two is filled in.
 */
@Entity
@Table(name = "product_operation_template_dependencies")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ProductOperationTemplateDependency {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "operation_id")
    private ProductOperationTemplate operation;

    /** A template group is a name, so the name is what is kept. */
    @Column(name = "trigger_group_name")
    private String triggerGroupName;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "required_operation_id", nullable = false)
    private ProductOperationTemplate requiredOperation;

    /** Repeated for the composite FKs: both sides belong to one product. */
    @Column(name = "product_id", nullable = false)
    private Long productId;

    @Column(name = "created_at", updatable = false)
    private OffsetDateTime createdAt;

    /** "g:štancovanje" for a group, "o12" for one template. */
    public String triggerKey() {
        return triggerGroupName != null ? groupKey(triggerGroupName) : "o" + operation.getId();
    }

    static String groupKey(String groupName) {
        return "g:" + groupName.trim().toLowerCase(Locale.ROOT);
    }

    @PrePersist
    void onCreate() {
        this.createdAt = OffsetDateTime.now();
    }
}
