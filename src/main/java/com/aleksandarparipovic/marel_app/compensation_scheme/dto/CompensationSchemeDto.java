package com.aleksandarparipovic.marel_app.compensation_scheme.dto;

import com.aleksandarparipovic.marel_app.compensation_scheme.CompensationScheme;

import java.time.OffsetDateTime;

public record CompensationSchemeDto(
        Long id,
        String code,
        String name,
        Boolean allowUnmappedCategories,
        /**
         * Whether work under this scheme earns a performance bonus. The create
         * form disables the bonus category on this flag rather than on the code,
         * so a scheme added tomorrow behaves correctly with no UI change.
         */
        Boolean allowsPerformanceBonus,
        /**
         * Whether the scheme pays the MONTHLY bonus today — its MONTHLY_BONUS line
         * in the adjustment matrix (MonthlyBonusPolicy), not allowsPerformanceBonus.
         * The create form enables the bonus category on THIS.
         */
        Boolean paysMonthlyBonus,
        String note,
        Boolean isActive,
        OffsetDateTime archivedAt
) {
    public static CompensationSchemeDto from(CompensationScheme scheme, boolean paysMonthlyBonus) {
        return new CompensationSchemeDto(
                scheme.getId(),
                scheme.getCode(),
                scheme.getName(),
                scheme.getAllowUnmappedCategories(),
                scheme.getAllowsPerformanceBonus(),
                paysMonthlyBonus,
                scheme.getNote(),
                scheme.getIsActive(),
                scheme.getArchivedAt());
    }
}
