package com.aleksandarparipovic.marel_app.dashboard.board.dto;

import com.aleksandarparipovic.marel_app.dashboard.dto.AdminDashboardResponse.Block;

import java.time.LocalDate;

/** What the catalogue still lacks, and what in it nobody uses. */
public record CatalogHealth(
        Block<IncompleteProduct> incomplete,
        int unusedProductDays,
        Block<UnusedItem> unusedProducts,
        int unusedOperationDays,
        Block<UnusedItem> unusedOperations
) {

    public record IncompleteProduct(
            Long id,
            String name,
            String code,
            boolean missingFamily,
            boolean missingCatalogNumber,
            boolean missingImage,
            boolean missingOperations,
            /** Active operations that ask for a norm and have none. */
            int operationsWithoutNorm
    ) {}

    public record UnusedItem(
            Long id,
            String name,
            /** The product's family, or the operation's product. */
            String context,
            LocalDate lastWorkedOn,
            /** Days since the last entry; null when there never was one. */
            Long days
    ) {}
}
