package com.aleksandarparipovic.marel_app.operation.dto;

import java.util.List;

import lombok.Data;

/**
 * The values an operation is bound to — at most one per attribute, combined
 * with AND. An empty (or null) set clears the binding.
 *
 * <p>The singular field is the pre-multi contract and is still honored when
 * the list is absent, so an older client keeps working across a deploy.
 */
@Data
public class OperationBindingRequest {
    private Long variantAttributeOptionId;
    private List<Long> variantAttributeOptionIds;

    /** The requested values under either spelling; never null. */
    public List<Long> resolvedOptionIds() {
        if (variantAttributeOptionIds != null) {
            return variantAttributeOptionIds;
        }
        return variantAttributeOptionId == null ? List.of() : List.of(variantAttributeOptionId);
    }
}
