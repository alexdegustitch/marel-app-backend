package com.aleksandarparipovic.marel_app.product_operation_template;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ProductOperationTemplateRepository extends JpaRepository<ProductOperationTemplate, Long> {

    /** The whole template of a product, in order. */
    List<ProductOperationTemplate> findByProduct_IdOrderBySortOrderAscOpNameAsc(Long productId);

    /** Members of a template group — a group is a name here, compared case-insensitively. */
    @Query("""
        SELECT o FROM ProductOperationTemplate o
        WHERE o.product.id = :productId AND LOWER(o.groupName) = LOWER(:groupName)
        ORDER BY o.sortOrder, o.opName
        """)
    List<ProductOperationTemplate> findGroupMembers(
            @Param("productId") Long productId, @Param("groupName") String groupName);

    /** The active templates, in order — what another product takes over. */
    List<ProductOperationTemplate> findByProduct_IdAndIsActiveTrueOrderBySortOrderAscOpNameAsc(Long productId);

    /** Active or archived, those one attribute determines — their names carry its placeholder. */
    @Query("""
        SELECT DISTINCT o FROM ProductOperationTemplate o JOIN o.bindingAttributes b
        WHERE b.attribute.id = :attributeId
        """)
    List<ProductOperationTemplate> findByAttribute(@Param("attributeId") Long attributeId);

    /*
     * "Does another template operation of THIS product already carry this name" —
     * uniqueness is per product (uq_product_operation_templates_name_ci). Excludes
     * an id so saving without renaming does not find itself and refuse.
     */
    @Query("""
        SELECT COUNT(o) > 0 FROM ProductOperationTemplate o
        WHERE o.product.id = :productId
          AND LOWER(o.opName) = LOWER(:opName)
          AND (:excludeId IS NULL OR o.id <> :excludeId)
        """)
    boolean opNameTakenByAnother(
            @Param("productId") Long productId,
            @Param("opName") String opName,
            @Param("excludeId") Long excludeId);
}
