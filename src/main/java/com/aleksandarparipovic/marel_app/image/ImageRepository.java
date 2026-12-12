package com.aleksandarparipovic.marel_app.image;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;

@Repository
public interface ImageRepository extends JpaRepository<Image, Long> {

    List<Image> findByProductFamily_IdOrderBySortOrderAscIdAsc(Long familyId);

    List<Image> findByProductType_IdOrderBySortOrderAscIdAsc(Long typeId);

    List<Image> findByProduct_IdOrderBySortOrderAscIdAsc(Long productId);

    List<Image> findByProductVariant_IdOrderBySortOrderAscIdAsc(Long productVariantId);

    List<Image> findByEmployee_IdOrderBySortOrderAscIdAsc(Long employeeId);

    /** How many image links still point at a file — 0 after a detach means the file is now an orphan. */
    long countByFile_Id(Long fileId);

    interface ProductImageRow {
        Long getProductId();
        Long getFileId();
    }

    /** The products' OWN photos, each product's best first: the starred one, then by order. */
    @Query("""
            select i.product.id as productId, i.file.id as fileId
            from Image i
            where i.product.id in :productIds
            order by i.isPrimary desc, i.sortOrder asc, i.id asc
            """)
    List<ProductImageRow> findProductImagesBestFirst(@Param("productIds") Collection<Long> productIds);

    interface EmployeeImageRow {
        Long getEmployeeId();
        Long getFileId();
    }

    /** V101 — the employees' profile photos, each employee's best first. */
    @Query("""
            select i.employee.id as employeeId, i.file.id as fileId
            from Image i
            where i.employee.id in :employeeIds
            order by i.isPrimary desc, i.sortOrder asc, i.id asc
            """)
    List<EmployeeImageRow> findEmployeeImagesBestFirst(@Param("employeeIds") Collection<Long> employeeIds);

    interface TypeImageRow {
        Long getProductTypeId();
        Long getFileId();
    }

    /** The types' photos, each type's best first — what stands in for a product that has none. */
    @Query("""
            select i.productType.id as productTypeId, i.file.id as fileId
            from Image i
            where i.productType.id in :typeIds
            order by i.isPrimary desc, i.sortOrder asc, i.id asc
            """)
    List<TypeImageRow> findTypeImagesBestFirst(@Param("typeIds") Collection<Long> typeIds);
}
