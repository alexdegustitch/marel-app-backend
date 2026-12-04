package com.aleksandarparipovic.marel_app.auto_operation;

import com.aleksandarparipovic.marel_app.employee.Employee;
import com.aleksandarparipovic.marel_app.operation.Operation;
import com.aleksandarparipovic.marel_app.shift.Shift;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalTime;
import java.time.OffsetDateTime;

/**
 * One rule about an operation recurring in shifts — a šifarnik DEFAULT or an
 * employee's ASSIGNMENT, the V50/V67 reading of a nullable employee:
 *
 * <ul>
 *   <li>{@code employee} NULL → a default: this standalone operation recurs,
 *       in this shift ({@code shift} NULL = every shift), in this window —
 *       e.g. Higijena, every shift, the last 15 minutes.</li>
 *   <li>{@code employee} set → that person gets the operation drawn when their
 *       shift is created. {@code coverage} NULL = inherit the default's
 *       window; set = the person's own window for it.</li>
 * </ul>
 *
 * <p>Affects only what {@code AutoOperationLogWriter} draws next; it never
 * rewrites a karton row already written, which is also why there is no
 * valid_from/valid_to here — the written logs are the history.
 */
@Entity
@Table(name = "employee_auto_operations")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class EmployeeAutoOperation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** NULL = the šifarnik default; set = this employee's assignment. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "employee_id")
    private Employee employee;

    /** Standalone only — the service refuses anything with a product/norm. */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "operation_id", nullable = false)
    private Operation operation;

    /** NULL = the rule holds in every shift; set = only in that shift. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "shift_id")
    private Shift shift;

    /** NULL only on an assignment: inherit the default's window. */
    @Enumerated(EnumType.STRING)
    @Column(name = "coverage")
    private AutoOperationCoverage coverage;

    /** SHIFT_END / SHIFT_START only. */
    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.SMALLINT)
    @Column(name = "duration_min")
    private Integer durationMin;

    /** FIXED only. */
    @Column(name = "start_time")
    private LocalTime startTime;

    /** FIXED only; may be before startTime — a window across midnight. */
    @Column(name = "end_time")
    private LocalTime endTime;

    @Column(name = "note")
    private String note;

    @Column(name = "created_by")
    private Long createdBy;

    @Column(name = "created_at", nullable = false, updatable = false, insertable = false)
    private OffsetDateTime createdAt;

    /** Maintained by trg_03_eao_updated_at, never written from here. */
    @Column(name = "updated_at", insertable = false, updatable = false)
    private OffsetDateTime updatedAt;

    @Column(name = "archived_at")
    private OffsetDateTime archivedAt;

    @Column(name = "archived_by")
    private Long archivedBy;
}
