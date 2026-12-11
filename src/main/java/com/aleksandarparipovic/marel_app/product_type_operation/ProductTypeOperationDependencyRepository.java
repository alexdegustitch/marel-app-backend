package com.aleksandarparipovic.marel_app.product_type_operation;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ProductTypeOperationDependencyRepository
        extends JpaRepository<ProductTypeOperationDependency, Long> {

    /** Redovi u kojima je template operacija OKIDAČ — „koga povlačim". */
    List<ProductTypeOperationDependency> findByOperation_Id(Long templateOperationId);

    /** V100 — redovi jednog tipa u kojima je okidač grupa tog naziva. */
    List<ProductTypeOperationDependency> findByProductTypeIdAndTriggerGroupNameIgnoreCase(
            Long productTypeId, String triggerGroupName);

    /** Da li je template operacija nekome okidač — brana lancima (V89 pravilo). */
    boolean existsByOperation_Id(Long templateOperationId);
}
