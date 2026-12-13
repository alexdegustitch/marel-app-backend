package com.aleksandarparipovic.marel_app.customer_frequent_variant;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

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

    boolean existsByCustomerIdAndProductIdAndProductVariantIsNull(Long customerId, Long productId);

    boolean existsByCustomerIdAndProductIdAndPrimaryTrue(Long customerId, Long productId);

    /** The customer's rows for one product, oldest first — who inherits "primary". */
    List<CustomerFrequentVariant> findByCustomerIdAndProductIdOrderByIdAsc(Long customerId, Long productId);

    /**
     * Clears "primary" for one customer and product. Run and flushed BEFORE the
     * new primary is set, or the partial unique index sees two at once.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update CustomerFrequentVariant c set c.primary = false
             where c.customer.id = :customerId and c.product.id = :productId and c.primary = true
            """)
    int clearPrimary(@Param("customerId") Long customerId, @Param("productId") Long productId);
}
