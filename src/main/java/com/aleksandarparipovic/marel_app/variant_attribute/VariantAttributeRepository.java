package com.aleksandarparipovic.marel_app.variant_attribute;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;

@Repository
public interface VariantAttributeRepository extends JpaRepository<VariantAttribute, Long> {

    /** Every attribute of a product, archived ones included — the editing screen shows both. */
    List<VariantAttribute> findByProduct_IdOrderBySortOrderAscNameAsc(Long productId);

    /** The live attributes of a product — what a variant form offers. */
    List<VariantAttribute> findByProduct_IdAndArchivedAtIsNullOrderBySortOrderAscNameAsc(Long productId);

    /** What products took over from one retired type — see the controller's by-type read. */
    List<VariantAttribute> findByProductType_IdAndProductIsNotNullOrderBySortOrderAscNameAsc(Long productTypeId);

    @Query("""
        SELECT COUNT(a) > 0 FROM VariantAttribute a
        WHERE a.product.id = :productId
          AND LOWER(a.name) = LOWER(:name)
          AND a.archivedAt IS NULL
          AND (:excludeId IS NULL OR a.id <> :excludeId)
        """)
    boolean nameTakenInProductByAnother(
            @Param("productId") Long productId,
            @Param("name") String name,
            @Param("excludeId") Long excludeId);

    interface ProductAttributeRow {
        Long getProductId();
        Long getAttributeId();
        String getAttributeName();
    }

    /** The live attributes of several products at once, in display order. */
    @Query("""
        SELECT a.product.id AS productId, a.id AS attributeId, a.name AS attributeName
        FROM VariantAttribute a
        WHERE a.product.id IN :productIds
          AND a.archivedAt IS NULL
        ORDER BY a.sortOrder ASC, a.name ASC
        """)
    List<ProductAttributeRow> findLiveByProductIds(@Param("productIds") Collection<Long> productIds);
}
