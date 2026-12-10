package com.aleksandarparipovic.marel_app.operation;

import jakarta.persistence.*;
import lombok.*;

import java.time.OffsetDateTime;

/**
 * Okidač → uslovna operacija (V89).
 *
 * <p>"Sečenje lima" se radi SAMO kad se štancuje na običnoj presi; HICO presa
 * ga ne treba. Red ovde kaže: {@code requiredOperation} (uslovna) postoji samo
 * za komade koji prolaze kroz {@code operation} (okidač). Više okidača za istu
 * uslovnu je OR — zahtev se sabira po okidačima.
 *
 * <p>Smer POTREBE, ne smer vremena: uslovna sme biti i pre i posle okidača u
 * koraku ({@code operations.sort_order} i dalje nosi redosled). Kompozitni
 * FK-ovi drže obe strane na ISTOM proizvodu; servis drži ostatak —
 * {@code is_conditional} ⇔ postoji red koji operaciju zahteva, okidač nije sâm
 * uslovan (bez lanaca); uslovni članovi grupe nose iste okidače (2026-12-10).
 */
@Entity
@Table(name = "operation_dependencies")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class OperationDependency {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Okidač — operacija zbog koje uslovna postoji (Štancovanje obično). */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "operation_id", nullable = false)
    private Operation operation;

    /** Uslovna — operacija koja se radi samo uz okidač (Sečenje lima). */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "required_operation_id", nullable = false)
    private Operation requiredOperation;

    /** Denormalizovan za kompozitne FK-ove (V24/V77 obrazac): obe strane isti proizvod. */
    @Column(name = "product_id", nullable = false)
    private Long productId;

    @Column(name = "created_at", updatable = false)
    private OffsetDateTime createdAt;

    @PrePersist
    void onCreate() {
        this.createdAt = OffsetDateTime.now();
    }
}
