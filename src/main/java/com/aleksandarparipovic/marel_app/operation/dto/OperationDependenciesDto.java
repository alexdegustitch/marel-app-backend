package com.aleksandarparipovic.marel_app.operation.dto;

import java.util.List;

/**
 * Obe strane zavisnosti jedne operacije (V89), za sekciju „Zavisnosti" na
 * stranici operacije: čiji je ona uslov i od koga sama zavisi.
 */
public record OperationDependenciesDto(
        boolean conditional,
        /** Okidači OVE uslovne operacije — „ide samo uz: …". Prazno = obična. */
        List<OperationDependencyRefDto> dependsOn,
        /** Uslovne koje OVA operacija vuče — „zahteva pre sebe: …". */
        List<OperationDependencyRefDto> requiredBy
) {
}
