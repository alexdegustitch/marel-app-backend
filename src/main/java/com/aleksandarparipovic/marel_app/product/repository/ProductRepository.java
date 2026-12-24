package com.aleksandarparipovic.marel_app.product.repository;


import com.aleksandarparipovic.marel_app.product.Product;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface ProductRepository
        extends JpaRepository<Product, Long>,
        JpaSpecificationExecutor<Product>,
        ProductRepositoryCustom {

    List<Product> findByArchivedAtIsNullOrderByProductNameAsc();

    /**
     * Options for a lazy product dropdown: the typed fragment matched against
     * every part of the shown name (name, override, subtype, the viewer's own
     * display name) plus the product code, live products only, alphabetically.
     * {@code viewerRole} is the caller's role (never null; pass '' when there is
     * none) so what the viewer sees is also what their typed text matches.
     * The caller caps the page — a dropdown never needs the whole catalogue at
     * once.
     */
    @Query("""
            select p from Product p
            where p.archivedAt is null
              and (:q is null
                   or lower(p.productName) like :q
                   or lower(coalesce(p.subtype, '')) like :q
                   or lower(coalesce(p.productCode, '')) like :q
                   or lower(coalesce(p.baseCode, '')) like :q
                   or lower(coalesce(p.catalogNumber, '')) like :q
                   or exists (
                       select dno.id from DisplayNameOverride dno
                       where dno.entityType = com.aleksandarparipovic.marel_app.display_name.DisplayNameEntityType.PRODUCT
                         and dno.entityId = p.id
                         and dno.roleName = :viewerRole
                         and lower(dno.displayName) like :q))
            order by p.productName asc, p.id asc
            """)
    List<Product> searchOptions(@Param("q") String q,
                                @Param("viewerRole") String viewerRole,
                                org.springframework.data.domain.Pageable pageable);

    long countByArchivedAtIsNull();

    long countByArchivedAtIsNullAndActiveTrue();

    /** Live products that have not a single live operation attached. */
    @Query("""
            select count(p) from Product p
            where p.archivedAt is null
              and not exists (
                  select o.id from Operation o
                  where o.product = p and o.archivedAt is null
              )
            """)
    long countWithoutLiveOperations();

    /** Live operations on live products — the catalogue's operation total. */
    @Query("""
            select count(o) from Operation o
            where o.archivedAt is null and o.product.archivedAt is null
            """)
    long countLiveOperations();

    Optional<Product> findByIdAndArchivedAtIsNull(Long id);

    /** Every product of a type, archived included. */
    List<Product> findByProductType_IdOrderByProductNameAsc(Long productTypeId);

    List<Product> findByProductType_IdAndArchivedAtIsNullOrderByProductNameAsc(Long productTypeId);

    /** Every product of a family (V113), archived included. */
    List<Product> findByFamily_IdOrderByProductNameAsc(Long familyId);

    List<Product> findByFamily_IdAndArchivedAtIsNullOrderByProductNameAsc(Long familyId);

    /** Everything carrying this group label, archived included — what a rename touches. */
    List<Product> findByProductGroupIgnoreCase(String productGroup);

    /** One group and how many live products sort under it. */
    interface ProductGroupRow {
        String getName();
        long getProductCount();
    }

    /**
     * The groups in use on live products. A product with no label stands under
     * its own name, so one CALLED like a group counts in it — the same reading
     * the list's group filter and sort use.
     */
    @Query(value = """
            SELECT min(p.product_group) AS name, count(*) AS "productCount"
            FROM products p
            WHERE p.archived_at IS NULL
            GROUP BY lower(coalesce(p.product_group, p.product_name))
            HAVING count(p.product_group) > 0
            ORDER BY lower(min(p.product_group))
            """, nativeQuery = true)
    List<ProductGroupRow> findGroups();

    /** How OTHER products already spell this group, so one group never gets two spellings. */
    @Query("""
            select p.productGroup from Product p
            where lower(p.productGroup) = lower(:name)
              and (:excludeId is null or p.id <> :excludeId)
            order by p.id asc
            """)
    List<String> findGroupSpellings(@Param("name") String name, @Param("excludeId") Long excludeId);

    boolean existsByProductNameIgnoreCaseAndArchivedAtIsNull(String productName);

    /**
     * Every OTHER product — live or archived — carrying this catalogue number,
     * live ones first. The unique index uq_products_catalog_number_ci covers
     * archived rows too, so an archived holder blocks the number as surely as a
     * live one; this lets the refusal name it.
     */
    @Query("""
            select p from Product p
            where lower(p.catalogNumber) = lower(:catalogNumber)
              and (:excludeId is null or p.id <> :excludeId)
            order by p.archivedAt asc nulls first, p.id asc
            """)
    List<Product> findCatalogNumberHolders(@Param("catalogNumber") String catalogNumber,
                                           @Param("excludeId") Long excludeId);

    /** Same, for the product code (uq_products_product_code_ci, archived rows included). */
    @Query("""
            select p from Product p
            where lower(p.productCode) = lower(:productCode)
              and (:excludeId is null or p.id <> :excludeId)
            order by p.archivedAt asc nulls first, p.id asc
            """)
    List<Product> findProductCodeHolders(@Param("productCode") String productCode,
                                         @Param("excludeId") Long excludeId);

    /** "Does another live product already carry this name" — for renames. */
    @Query("""
            select count(p) > 0 from Product p
            where p.archivedAt is null
              and lower(p.productName) = lower(:productName)
              and (:excludeId is null or p.id <> :excludeId)
            """)
    boolean productNameTakenByAnother(@Param("productName") String productName,
                                      @Param("excludeId") Long excludeId);

    /**
     * Products whose name or code contains {@code q}, for the global
     * command-palette search. Case-insensitive, live products only, exact code
     * matches first; the caller caps the page.
     */
    @Query("""
            select p.id as id,
                   p.productName as productName,
                   p.productCode as productCode
            from Product p
            where p.archivedAt is null
              and (lower(p.productName) like lower(concat('%', :q, '%'))
                or lower(coalesce(p.productCode, '')) like lower(concat('%', :q, '%'))
                or lower(coalesce(p.description, '')) like lower(concat('%', :q, '%'))
                or exists (
                    select dno.id from DisplayNameOverride dno
                    where dno.entityType = com.aleksandarparipovic.marel_app.display_name.DisplayNameEntityType.PRODUCT
                      and dno.entityId = p.id
                      and dno.roleName = :viewerRole
                      and lower(dno.displayName) like lower(concat('%', :q, '%'))))
            order by case when lower(coalesce(p.productCode, '')) = lower(:q) then 0 else 1 end,
                     p.productName asc, p.id asc
            """)
    List<com.aleksandarparipovic.marel_app.search.dto.ProductSearchRow> searchTop(
            @Param("q") String q,
            @Param("viewerRole") String viewerRole,
            org.springframework.data.domain.Pageable pageable);

    /**
     * Diacritic-folding, any-token match for Sparky's fuzzy resolver. Both sides
     * are folded — the columns with Postgres {@code translate(lower(...))} (core
     * function, no extension), the query in Java before it is passed in — so
     * "kuciste pumpa" reaches "Kućište pumpe". A row matches when its folded name
     * or code contains ANY whitespace token of {@code folded}; the caller ranks
     * and caps. Live products only; capped at 25.
     */
    @Query(value = """
            SELECT p.id           AS id,
                   p.product_name AS productName,
                   p.product_code AS productCode
            FROM products p
            WHERE p.archived_at IS NULL
              AND EXISTS (
                  SELECT 1
                  FROM regexp_split_to_table(trim(:folded), '\\s+') AS tok
                  WHERE tok <> ''
                    AND (translate(lower(p.product_name), 'čćđšžČĆĐŠŽ', 'ccdszccdsz') LIKE '%' || tok || '%'
                      OR translate(lower(coalesce(p.product_code, '')), 'čćđšžČĆĐŠŽ', 'ccdszccdsz') LIKE '%' || tok || '%')
              )
            ORDER BY p.product_name ASC, p.id ASC
            LIMIT 25
            """, nativeQuery = true)
    List<com.aleksandarparipovic.marel_app.search.dto.ProductSearchRow> searchFolded(
            @Param("folded") String folded);

    /** Where a product is filed — so a list can link to the type and the family. */
    interface CatalogPlaceRow {
        Long getProductId();
        Long getProductTypeId();
        String getProductTypeCode();
        Long getFamilyId();
    }

    @Query("""
            select p.id as productId, t.id as productTypeId, p.baseCode as productTypeCode, f.id as familyId
            from Product p
            left join p.productType t
            left join p.family f
            where p.id in :productIds
            """)
    List<CatalogPlaceRow> findCatalogPlaces(@Param("productIds") Collection<Long> productIds);
}
