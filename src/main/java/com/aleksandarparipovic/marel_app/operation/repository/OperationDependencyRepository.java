package com.aleksandarparipovic.marel_app.operation.repository;

import com.aleksandarparipovic.marel_app.operation.OperationDependency;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface OperationDependencyRepository extends JpaRepository<OperationDependency, Long> {

    /** Redovi u kojima je operacija USLOVNA — njeni okidači. */
    List<OperationDependency> findByRequiredOperation_Id(Long operationId);

    /** Redovi u kojima je operacija OKIDAČ — uslovne koje vuče. */
    List<OperationDependency> findByOperation_Id(Long operationId);

    /** Da li je operacija nekome okidač — brana lancima i vodič za arhiviranje. */
    boolean existsByOperation_Id(Long operationId);

    /** Sve zavisnosti jednog proizvoda — jedan upit za ceo konfigurator/picker. */
    List<OperationDependency> findByProductId(Long productId);
}
