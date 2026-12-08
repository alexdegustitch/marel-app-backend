package com.aleksandarparipovic.marel_app.operation.dto;

import lombok.Data;

import java.time.LocalDate;


@Data
public class OperationDto {

    private Long id;
    private Long productId;
    private String operationName;

    /**
     * The operation's own (viewer-independent) name. {@code operationName} above
     * carries the viewer's display name, so rename forms MUST prefill from this
     * field — writing the display name back as the real name would silently
     * rename the operation for everybody.
     */
    private String standardName;
    /** V92 — šablon naziva sa placeholderima, ili null kad je naziv ručni. */
    private String operationNameTemplate;

    /** The operation's own description — read by the add-operations drawer so a
     * copy carries the source's definition, not only its name. */
    private String description;

    private Integer minNorm;
    private Integer maxNorm;
    private Boolean normRequired;
    private Integer unitsPerProduct;
    private LocalDate normDate;

    /**
     * The norm in force was entered without a date on purpose. The screens read
     * "privremena" where the date would be, rather than showing nothing and
     * leaving the reader to guess whether somebody forgot.
     */
    private Boolean normTemporary;

    /**
     * Which work category the operation belongs to. The label is resolved by the
     * caller from the shared category options (which carry translations), so the
     * name is never duplicated — and never drifts — across read paths.
     */
    private Long workCodeCategoryId;

    // ── V77: binding, group, step ────────────────────────────────────────────

    /** Step within the product; equal numbers run in parallel, null = unplaced. */
    private Integer sortOrder;

    /** The group of interchangeable machine-operations, when it is in one. */
    private Long operationGroupId;
    private String operationGroupName;
    /** The member manufacturing time preselects and razrada names. */
    private Boolean groupDefault;

    /**
     * The binding: the attribute value this operation exists for. All four null
     * = the operation applies to every variant of its product (every pre-V77
     * operation). The karton badge and the "važi za" chip read these. Since the
     * multi-attribute binding they carry the FIRST row of {@link #bindings};
     * the list is the whole truth.
     */
    private Long bindingAttributeId;
    private String bindingAttributeName;
    private Long bindingOptionId;
    private String bindingOptionValue;

    /** The whole binding — one row per attribute, AND across rows; empty = every variant. */
    private java.util.List<OperationBindingDto> bindings;

    // ── V89: uslovna operacija ───────────────────────────────────────────────

    /** Uslovna ulazi u zahtev i u vreme izrade samo kroz okidače iz {@link #dependsOn}. */
    private Boolean conditional;

    /**
     * Okidači ove USLOVNE operacije („ide samo uz: …"). Konfigurator vremena
     * izrade iz ovoga zna da uz izbor člana grupe upali/ugasi uslovne redove.
     */
    private java.util.List<OperationDependencyRefDto> dependsOn;
}
