package com.aleksandarparipovic.marel_app.product_substitute;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface ProductSubstituteRepository extends JpaRepository<ProductSubstitute, Long> {

    List<ProductSubstitute> findByProduct_IdOrderByIdAsc(Long productId);

    List<ProductSubstitute> findByProduct_IdAndArchivedAtIsNullAndIsActiveTrueOrderByIdAsc(Long productId);

    /** Every live substitute's identifiers in one read — the picker options join. */
    @Query("""
            select s from ProductSubstitute s
            where s.archivedAt is null and s.isActive = true
            """)
    List<ProductSubstitute> findAllLiveActive();

    /*
     * "Does another live substitute OF THIS PRODUCT already carry this code"
     * (V98: the code is unique within a product, not across the system).
     * Excludes an id so an update that leaves the code alone does not find
     * itself. The database has the last word
     * (uq_product_substitutes_product_code_ci); this exists so the refusal
     * reads as a sentence. That the product's OWN code differs is the
     * services' job — no index spans the two tables.
     */
    @Query("""
            select count(s) > 0 from ProductSubstitute s
            where s.archivedAt is null
              and s.product.id = :productId
              and lower(s.code) = lower(:code)
              and (:excludeId is null or s.id <> :excludeId)
            """)
    boolean codeTakenInProduct(@Param("productId") Long productId,
                               @Param("code") String code,
                               @Param("excludeId") Long excludeId);

    @Query("""
            select count(s) > 0 from ProductSubstitute s
            where s.archivedAt is null
              and lower(s.catalogNumber) = lower(:catalogNumber)
              and (:excludeId is null or s.id <> :excludeId)
            """)
    boolean catalogNumberTakenByAnother(@Param("catalogNumber") String catalogNumber,
                                        @Param("excludeId") Long excludeId);

    /** Is any order line, live or archived, holding this substitute? History keeps it. */
    @Query("""
            select count(li) > 0 from ProductionOrderLineItem li
            where li.productSubstitute.id = :substituteId
            """)
    boolean isReferenced(@Param("substituteId") Long substituteId);

    /** The same gates as {@link #findAllLiveActive()}, for one page of products. */
    @Query("""
            select s from ProductSubstitute s
            where s.product.id in :productIds
              and s.archivedAt is null and s.isActive = true
            order by s.id asc
            """)
    List<ProductSubstitute> findLiveActiveByProductIds(@Param("productIds") Collection<Long> productIds);
}
