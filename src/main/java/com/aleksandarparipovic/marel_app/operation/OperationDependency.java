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

    /** Okidač — operacija zbog koje uslovna postoji (Štancovanje obično). Null kad je okidač grupa. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "operation_id")
    private Operation operation;

    /**
     * Okidač je CELA grupa (V100) — „uz Štancovanje, na bilo kojoj mašini".
     * Prati članstvo: važe članovi koje grupa ima sada. Tačno jedno od ova dva
     * polja je popunjeno (chk_od_one_trigger).
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "operation_group_id")
    private OperationGroup operationGroup;

    /** Uslovna — operacija koja se radi samo uz okidač (Sečenje lima). */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "required_operation_id", nullable = false)
    private Operation requiredOperation;

    /** Denormalizovan za kompozitne FK-ove (V24/V77 obrazac): obe strane isti proizvod. */
    @Column(name = "product_id", nullable = false)
    private Long productId;

    @Column(name = "created_at", updatable = false)
    private OffsetDateTime createdAt;

    /**
     * Operacije koje ovaj okidač predstavlja: ona sama, ili svi članovi grupe.
     * JEDINO mesto koje razlikuje mašinu od grupe — čitaoci rade nad skupom.
     */
    public java.util.List<Operation> triggerOperations() {
        return operationGroup != null
                ? java.util.List.copyOf(operationGroup.getMembers())
                : java.util.List.of(operation);
    }

    /**
     * Isto, ali bez arhiviranih mašina grupe — za prikaz. Ostane li grupa bez
     * ijedne žive, prikazuju se sve, kao i arhivirana operacija-okidač: uslov
     * postoji i ne sme da nestane sa ekrana.
     */
    public java.util.List<Operation> liveTriggerOperations() {
        java.util.List<Operation> all = triggerOperations();
        if (operationGroup == null) {
            return all;
        }
        java.util.List<Operation> live = all.stream().filter(o -> !o.isArchived()).toList();
        return live.isEmpty() ? all : live;
    }

    /** Identitet okidača: „g7" za grupu, „o12" za operaciju. */
    public String triggerKey() {
        return operationGroup != null ? "g" + operationGroup.getId() : "o" + operation.getId();
    }

    @PrePersist
    void onCreate() {
        this.createdAt = OffsetDateTime.now();
    }
}
