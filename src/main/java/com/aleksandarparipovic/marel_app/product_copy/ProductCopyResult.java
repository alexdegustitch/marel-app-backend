package com.aleksandarparipovic.marel_app.product_copy;

import java.util.List;

/**
 * What a copy did — or, from the preview, what it would do.
 *
 * @param notes what arrived differently from how it stands on the source, one sentence each
 */
public record ProductCopyResult(
        Section specLines,
        Section variantAttributes,
        Section operations,
        Section operationGroups,
        Section operationTemplates,
        List<String> notes
) {

    public record Section(List<Item> added, List<Item> skipped) {
    }

    /** @param detail for an added row what came with it, for a skipped one why; may be null */
    public record Item(String name, String detail) {
    }
}
