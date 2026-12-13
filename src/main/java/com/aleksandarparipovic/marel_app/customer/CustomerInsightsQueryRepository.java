package com.aleksandarparipovic.marel_app.customer;

import com.aleksandarparipovic.marel_app.customer.dto.CustomerProductTotalRow;
import com.aleksandarparipovic.marel_app.customer.dto.CustomerTopProductRow;
import com.aleksandarparipovic.marel_app.production_order.ProductionOrderStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;

/**
 * The read-only questions the customer pages ask about ORDERS — how many, how
 * many still open, what gets ordered most. Its own repository rather than more
 * methods on {@link CustomerRepository}, the way order progress keeps its
 * queries in a query repository: these aggregate other tables and store
 * nothing.
 *
 * <p>Everything here counts live (non-archived) orders only, so the figures
 * agree with what the order lists under them show.
 */
public interface CustomerInsightsQueryRepository extends Repository<Customer, Long> {

    /** Production-order figures for a page of customers, one grouped query for the page. */
    @Query("""
        select o.customer.id as customerId,
               count(o) as total,
               sum(case when o.status = :active then 1 else 0 end) as active,
               max(o.orderDate) as lastOrderDate
        from ProductionOrder o
        where o.customer.id in :customerIds
          and o.archivedAt is null
        group by o.customer.id
        """)
    List<ProductionOrderCounts> productionOrderCounts(
            @Param("customerIds") Collection<Long> customerIds,
            @Param("active") ProductionOrderStatus active);

    /** Sample-order figures for a page of customers. Open means not yet closed. */
    @Query("""
        select s.customer.id as customerId,
               count(s) as total,
               sum(case when s.status is null or lower(s.status) <> 'closed' then 1 else 0 end) as open
        from SampleOrder s
        where s.customer.id in :customerIds
          and s.archivedAt is null
        group by s.customer.id
        """)
    List<SampleOrderCounts> sampleOrderCounts(@Param("customerIds") Collection<Long> customerIds);

    /** Active customers with at least one live production order still in {@code active}. */
    @Query("""
        select count(c) from Customer c
        where c.isActive = true
          and exists (
              select 1 from ProductionOrder o
              where o.customer = c
                and o.archivedAt is null
                and o.status = :active)
        """)
    long countCustomersWithActiveOrders(@Param("active") ProductionOrderStatus active);

    /**
     * What this customer orders most, summed from the live lines of their live
     * production orders. The caller caps the page — the panel shows a handful,
     * not the catalogue.
     */
    @Query("""
        select new com.aleksandarparipovic.marel_app.customer.dto.CustomerTopProductRow(
               p.id, p.productName, p.productCode,
               sum(li.quantity), count(distinct o.id), max(o.orderDate))
        from ProductionOrderLineItem li
        join li.productionOrder o
        join li.product p
        where o.customer.id = :customerId
          and o.archivedAt is null
          and li.isActive = true
          and li.archivedAt is null
        group by p.id, p.productName, p.productCode
        order by sum(li.quantity) desc, max(o.orderDate) desc, p.id asc
        """)
    List<CustomerTopProductRow> topProducts(@Param("customerId") Long customerId, Pageable pageable);

    /**
     * Everything this customer has ordered, one row per product, searched and
     * paged BY THE SERVER — {@link #topProducts} grown into a table. {@code q}
     * is matched against the product's name, code and catalogue number;
     * callers pass "" for "no search", never null, so the parameter keeps a
     * type the database can see.
     *
     * <p>The variant join is LEFT and explicit: an implicit
     * {@code li.productVariant.id} in the count would inner-join and silently
     * drop every line ordered without a variant from the sums.
     */
    @Query(value = """
        select new com.aleksandarparipovic.marel_app.customer.dto.CustomerProductTotalRow(
               p.id, p.productName, p.productCode, p.catalogNumber,
               sum(li.quantity), count(distinct o.id),
               count(distinct v.id), max(o.orderDate))
        from ProductionOrderLineItem li
        join li.productionOrder o
        join li.product p
        left join li.productVariant v
        where o.customer.id = :customerId
          and o.archivedAt is null
          and li.isActive = true
          and li.archivedAt is null
          and (lower(p.productName) like lower(concat('%', :q, '%'))
            or lower(coalesce(p.productCode, '')) like lower(concat('%', :q, '%'))
            or lower(coalesce(p.catalogNumber, '')) like lower(concat('%', :q, '%')))
        group by p.id, p.productName, p.productCode, p.catalogNumber
        order by sum(li.quantity) desc, max(o.orderDate) desc, p.id asc
        """, countQuery = """
        select count(distinct p.id)
        from ProductionOrderLineItem li
        join li.productionOrder o
        join li.product p
        where o.customer.id = :customerId
          and o.archivedAt is null
          and li.isActive = true
          and li.archivedAt is null
          and (lower(p.productName) like lower(concat('%', :q, '%'))
            or lower(coalesce(p.productCode, '')) like lower(concat('%', :q, '%'))
            or lower(coalesce(p.catalogNumber, '')) like lower(concat('%', :q, '%')))
        """)
    Page<CustomerProductTotalRow> productTotals(
            @Param("customerId") Long customerId,
            @Param("q") String q,
            Pageable pageable);

    /**
     * One product's total, unfolded by variant, for one customer. The null
     * group collects the lines that named no variant. Labels are the
     * entities' to print, so this returns ids and the service looks the
     * variants up.
     */
    @Query("""
        select v.id as variantId,
               sum(li.quantity) as totalQuantity,
               count(distinct o.id) as orderCount,
               max(o.orderDate) as lastOrderDate
        from ProductionOrderLineItem li
        join li.productionOrder o
        left join li.productVariant v
        where o.customer.id = :customerId
          and li.product.id = :productId
          and o.archivedAt is null
          and li.isActive = true
          and li.archivedAt is null
        group by v.id
        order by sum(li.quantity) desc, max(o.orderDate) desc
        """)
    List<VariantTotals> variantTotals(
            @Param("customerId") Long customerId,
            @Param("productId") Long productId);

    interface VariantTotals {
        Long getVariantId();
        long getTotalQuantity();
        long getOrderCount();
        LocalDate getLastOrderDate();
    }

    interface ProductionOrderCounts {
        Long getCustomerId();
        long getTotal();
        long getActive();
        LocalDate getLastOrderDate();
    }

    interface SampleOrderCounts {
        Long getCustomerId();
        long getTotal();
        long getOpen();
    }
}
