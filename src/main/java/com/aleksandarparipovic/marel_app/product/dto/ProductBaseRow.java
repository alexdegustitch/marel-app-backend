package com.aleksandarparipovic.marel_app.product.dto;

public record ProductBaseRow(
        Long productId,
        String productName,
        String productCode,
        String description,
        Boolean active,

        // Catalogue hierarchy + catalogue fields (all optional; null = uncategorised).
        Long productTypeId,
        String productTypeName,
        Long familyId,
        String familyName,
        String catalogNumber,
        String subtype,
        String supervisorName,
        /**
         * What to actually show: the viewer's role's own name when one is kept,
         * else productName [+ " " + subtype]. (The global displayName override
         * was dropped by V86.)
         */
        String effectiveDisplayName,
        /** An INTERNI proizvod — internal work holder, never on an order. */
        Boolean virtual,
        /** Null = live. The page opens either way; archived draws the banner. */
        java.time.OffsetDateTime archivedAt,

        /** V113 — first half of the "Kod"; the subtype is the second. */
        String baseCode,
        String standard,
        String note,
        /** The shared label as stored; null when the product stands on its own. */
        String productGroup
) {}
