package com.aleksandarparipovic.marel_app.customer_frequent_variant;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface CustomerFrequentVariantRepository extends JpaRepository<CustomerFrequentVariant, Long> {

    /**
     * Everything one customer has marked, product and variant fetched along —
     * the order form filters by product on its side, so one request covers the
     * whole order being typed.
     */
    @EntityGraph(attributePaths = {"product", "productVariant"})
    List<CustomerFrequentVariant> findByCustomerIdOrderByProductIdAscIdAsc(Long customerId);

    boolean existsByCustomerIdAndProductVariantId(Long customerId, Long productVariantId);
}
