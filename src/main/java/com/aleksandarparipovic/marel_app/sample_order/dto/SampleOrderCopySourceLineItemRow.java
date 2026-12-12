package com.aleksandarparipovic.marel_app.sample_order.dto;

import java.util.List;

/**
 * One line of a past sample order, as the copy picker needs it.
 *
 * <p><b>Carries everything a copy needs, not everything a line has.</b> The
 * product, the opis the shop floor works from, the note and the quantity —
 * because the copy is made in the browser from exactly this and nothing else. A
 * field missing here is a field that silently does not survive the copy.
 */
public record SampleOrderCopySourceLineItemRow(
        Long id,
        Integer lineOrder,
        Long productId,
        String productName,
        String productCode,
        /**
         * The variant the line was ordered in (V78); all three null on a product
         * without variants. Shown so two lines of the same product can be told
         * apart — the copy itself does not carry it, the variant is chosen anew.
         */
        Long productVariantId,
        String productVariantLabel,
        /** The same variant spelled out attribute by attribute ("Ploča: Hrast · Noge: Čelik"). */
        String productVariantAttributes,
        /** The description the shop floor works from — "opis za radnike". */
        String productDescription,
        String note,
        Integer quantity,
        /** The line's note list, for reading — the copy does not carry these. */
        List<String> notes,
        /** The search found something on THIS line. */
        boolean matched
) {
}
