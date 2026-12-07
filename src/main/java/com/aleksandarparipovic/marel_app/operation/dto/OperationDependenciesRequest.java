package com.aleksandarparipovic.marel_app.operation.dto;

import lombok.Data;

import java.util.List;

/**
 * Postavlja okidače USLOVNE operacije (V89): cela lista odjednom, kao binding.
 * Prazna lista vraća operaciju u običnu (skida flag i briše redove).
 */
@Data
public class OperationDependenciesRequest {
    private List<Long> triggerOperationIds;

    public List<Long> resolvedTriggerIds() {
        return triggerOperationIds == null ? List.of() : triggerOperationIds;
    }
}
