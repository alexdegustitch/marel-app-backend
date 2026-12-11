package com.aleksandarparipovic.marel_app.product_type_operation;

import jakarta.persistence.*;
import lombok.*;

import java.time.OffsetDateTime;

/**
 * Okidač → uslovna između TEMPLATE operacija jednog tipa (V90, ogledalo V89).
 *
 * <p>Red kaže: {@code requiredOperation} (uslovna) postoji samo za komade koji
 * prolaze kroz {@code operation} (okidač). Pri kopiranju šablona na proizvod
 * par se materijalizuje kao pravi {@code operation_dependencies} red — kad su
 * oba kraja povučena, ili okidač već živi na proizvodu pod istim imenom;
 * okidač koji nedostaje ispušta par uz upozorenje (vlasnikova odluka 2).
 */
@Entity
@Table(name = "product_type_operation_dependencies")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ProductTypeOperationDependency {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Okidač — template operacija zbog koje uslovna postoji. Null kad je okidač grupa. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "operation_id")
    private ProductTypeOperation operation;

    /**
     * Okidač je CELA grupa šablona (V100) — u šablonu je grupa naziv, pa se
     * čuva naziv. Tačno jedno od ova dva polja je popunjeno.
     */
    @Column(name = "trigger_group_name")
    private String triggerGroupName;

    /** Uslovna — template operacija koja ide samo uz okidač. */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "required_operation_id", nullable = false)
    private ProductTypeOperation requiredOperation;

    /** Denormalizovan za kompozitne FK-ove: obe strane isti tip. */
    @Column(name = "product_type_id", nullable = false)
    private Long productTypeId;

    @Column(name = "created_at", updatable = false)
    private OffsetDateTime createdAt;

    /** Identitet okidača: „g:štancovanje" za grupu, „o12" za operaciju. */
    public String triggerKey() {
        return triggerGroupName != null ? groupKey(triggerGroupName) : "o" + operation.getId();
    }

    static String groupKey(String groupName) {
        return "g:" + groupName.trim().toLowerCase(java.util.Locale.ROOT);
    }

    @PrePersist
    void onCreate() {
        this.createdAt = OffsetDateTime.now();
    }
}
