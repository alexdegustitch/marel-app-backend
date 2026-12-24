package com.aleksandarparipovic.marel_app.product_operation_template;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ProductOperationTemplateDependencyRepository
        extends JpaRepository<ProductOperationTemplateDependency, Long> {

    /** Redovi u kojima je template operacija OKIDAČ — „koga povlačim". */
    List<ProductOperationTemplateDependency> findByOperation_Id(Long templateOperationId);

    /** redovi jednog proizvoda u kojima je okidač grupa tog naziva. */
    List<ProductOperationTemplateDependency> findByProductIdAndTriggerGroupNameIgnoreCase(
            Long productId, String triggerGroupName);

    /** Da li je template operacija nekome okidač — brana lancima. */
    boolean existsByOperation_Id(Long templateOperationId);
}
