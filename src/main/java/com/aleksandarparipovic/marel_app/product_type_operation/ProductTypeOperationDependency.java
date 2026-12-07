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

    /** Okidač — template operacija zbog koje uslovna postoji. */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "operation_id", nullable = false)
    private ProductTypeOperation operation;

    /** Uslovna — template operacija koja ide samo uz okidač. */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "required_operation_id", nullable = false)
    private ProductTypeOperation requiredOperation;

    /** Denormalizovan za kompozitne FK-ove: obe strane isti tip. */
    @Column(name = "product_type_id", nullable = false)
    private Long productTypeId;

    @Column(name = "created_at", updatable = false)
    private OffsetDateTime createdAt;

    @PrePersist
    void onCreate() {
        this.createdAt = OffsetDateTime.now();
    }
}
