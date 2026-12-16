package com.aleksandarparipovic.marel_app.customer_mailing_list;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface CustomerMailingListRepository extends JpaRepository<CustomerMailingList, Long> {

    /** The customer's lists, the starred one first, then as they were added. */
    @EntityGraph(attributePaths = "mailingList")
    List<CustomerMailingList> findByCustomerIdOrderByPrimaryDescIdAsc(Long customerId);

    Optional<CustomerMailingList> findByCustomerIdAndMailingListId(Long customerId, Long mailingListId);

    /** Every active customer's lists at once, for the order form's customer options. */
    @Query("""
            select l from CustomerMailingList l
              join fetch l.mailingList
             where l.customer.isActive = true
             order by l.primary desc, l.id asc
            """)
    List<CustomerMailingList> findAllOfActiveCustomers();

    /**
     * Clears the star for one customer. Run and flushed BEFORE the new one is
     * set, or the partial unique index sees two at once.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update CustomerMailingList l set l.primary = false
             where l.customer.id = :customerId and l.primary = true
            """)
    int clearPrimary(@Param("customerId") Long customerId);
}
