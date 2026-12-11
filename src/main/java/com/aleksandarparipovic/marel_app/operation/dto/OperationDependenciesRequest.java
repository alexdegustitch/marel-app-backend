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

    /** V100 — okidači koji su cele grupe zamenjivih mašina; izostavljeno = nijedna. */
    private List<Long> triggerGroupIds;

    public List<Long> resolvedTriggerGroupIds() {
        return triggerGroupIds == null ? List.of() : triggerGroupIds;
    }

    public List<Long> resolvedTriggerIds() {
        return triggerOperationIds == null ? List.of() : triggerOperationIds;
    }
}
