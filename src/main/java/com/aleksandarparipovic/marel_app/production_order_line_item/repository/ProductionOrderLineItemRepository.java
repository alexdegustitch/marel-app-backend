package com.aleksandarparipovic.marel_app.production_order_line_item.repository;

import com.aleksandarparipovic.marel_app.product.dto.ProductProductionOrderRow;
import com.aleksandarparipovic.marel_app.production_order.ProductionOrderStatus;
import com.aleksandarparipovic.marel_app.production_order_line_item.ProductionOrderLineItem;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;

@Repository
public interface ProductionOrderLineItemRepository extends JpaRepository<ProductionOrderLineItem, Long> {

    List<ProductionOrderLineItem> findByProductionOrder_IdAndIsActiveIsTrueOrderByLineOrderAsc(Long productionOrderId);

    List<ProductionOrderLineItem> findByProductionOrder_IdInAndIsActiveIsTrue(List<Long> productionOrderIds);

    /**
     * The live lines of several orders at once, with their products already
     * loaded.
     *
     * <p>The fetch is the point: a page of orders read line by line would ask
     * the database for the product name once per line. Callers must skip this
     * when the id list is empty — an empty IN is not a question the database
     * accepts.
     */
    @Query("""
            select li from ProductionOrderLineItem li
            join fetch li.product
            left join fetch li.productVariant
            where li.productionOrder.id in :productionOrderIds
              and li.isActive = true
              and li.archivedAt is null
            order by li.lineOrder asc, li.id asc
            """)
    List<ProductionOrderLineItem> findActiveWithProductByOrderIds(@Param("productionOrderIds") List<Long> productionOrderIds);

    /**
     * Every live production order the product appears on.
     * Archived or deactivated lines and orders are excluded on both sides — a
     * removed line must not resurrect the order on the product's page.
     * Ordering comes from the caller (the product page sorts server-side);
     * {@code pattern} is a ready-made lower-cased LIKE pattern over the
     * order's code and name, or null for "all"; with {@code filtered} the rows
     * narrow to the lines ordering one of {@code variantIds} (the service
     * resolves the chosen attribute values to variants; the list is never
     * empty — no match returns without asking). The variant join stays LEFT —
     * lines from before the product had variants carry none.
     */
    @Query("""
            select new com.aleksandarparipovic.marel_app.product.dto.ProductProductionOrderRow(
                po.id, po.code, po.name, po.status, po.orderDate, po.deliveryDeadline, li.quantity, li.note,
                cust.name, pv.id)
            from ProductionOrderLineItem li
            join li.productionOrder po
            left join po.customer cust
            left join li.productVariant pv
            where li.product.id = :productId
              and li.isActive = true
              and li.archivedAt is null
              and po.isActive = true
              and po.archivedAt is null
              and (:filtered = false or pv.id in :variantIds)
              and (:pattern is null
                   or lower(po.code) like :pattern
                   or lower(po.name) like :pattern
                   or lower(cust.name) like :pattern
                   or lower(po.deliveryDeadline) like :pattern)
            """)
    List<ProductProductionOrderRow> findOrderRowsByProductId(@Param("productId") Long productId,
                                                             @Param("pattern") String pattern,
                                                             @Param("filtered") boolean filtered,
                                                             @Param("variantIds") List<Long> variantIds,
                                                             Sort sort);

    /** The unfiltered rows — every live line of the product. */
    default List<ProductProductionOrderRow> findOrderRowsByProductId(
            Long productId, String pattern, Sort sort) {
        return findOrderRowsByProductId(productId, pattern, false, List.of(-1L), sort);
    }

    /**
     * The same rows as {@link #findOrderRowsByProductId}, one PAGE at a time —
     * the operation page shows ten orders and pages through the rest on the
     * server, so an operation on a thousand orders never ships a thousand rows.
     *
     * <p>Only the lines {@code :operationId} applies to (its V77 binding): a
     * line whose variant lacks a value the operation is bound to is not one of
     * that operation's lines. A line with no variant stays.
     */
    @Query(value = """
            select new com.aleksandarparipovic.marel_app.product.dto.ProductProductionOrderRow(
                po.id, po.code, po.name, po.status, po.orderDate, po.deliveryDeadline, li.quantity, li.note,
                cust.name, pv.id)
            from ProductionOrderLineItem li
            join li.productionOrder po
            left join po.customer cust
            left join li.productVariant pv
            where li.product.id = :productId
              and li.isActive = true
              and li.archivedAt is null
              and po.isActive = true
              and po.archivedAt is null
              and (:activeOnly = false
                   or po.status = com.aleksandarparipovic.marel_app.production_order.ProductionOrderStatus.CREATED)
              and not exists (
                   select 1 from com.aleksandarparipovic.marel_app.operation.OperationVariantOption ovo
                   where ovo.operation.id = :operationId
                     and pv.id is not null
                     and not exists (
                         select 1 from com.aleksandarparipovic.marel_app.product_variant.ProductVariantValue pvv
                         where pvv.variant.id = pv.id
                           and pvv.option.id = ovo.option.id))
              and (:pattern is null
                   or lower(po.code) like :pattern
                   or lower(po.name) like :pattern
                   or lower(cust.name) like :pattern
                   or lower(po.deliveryDeadline) like :pattern)
            """,
            countQuery = """
            select count(li)
            from ProductionOrderLineItem li
            join li.productionOrder po
            left join li.productVariant pv
            left join po.customer cust
            where li.product.id = :productId
              and li.isActive = true
              and li.archivedAt is null
              and po.isActive = true
              and po.archivedAt is null
              and (:activeOnly = false
                   or po.status = com.aleksandarparipovic.marel_app.production_order.ProductionOrderStatus.CREATED)
              and not exists (
                   select 1 from com.aleksandarparipovic.marel_app.operation.OperationVariantOption ovo
                   where ovo.operation.id = :operationId
                     and pv.id is not null
                     and not exists (
                         select 1 from com.aleksandarparipovic.marel_app.product_variant.ProductVariantValue pvv
                         where pvv.variant.id = pv.id
                           and pvv.option.id = ovo.option.id))
              and (:pattern is null
                   or lower(po.code) like :pattern
                   or lower(po.name) like :pattern
                   or lower(cust.name) like :pattern
                   or lower(po.deliveryDeadline) like :pattern)
            """)
    Page<ProductProductionOrderRow> findOrderPageByProductId(@Param("productId") Long productId,
                                                             @Param("pattern") String pattern,
                                                             @Param("activeOnly") boolean activeOnly,
                                                             @Param("operationId") Long operationId,
                                                             Pageable pageable);

    /**
     * How many live ORDERS (not lines) carry the product — a product on three
     * lines of one order counts once. {@code activeOnly} keeps the CREATED
     * ones, the same narrowing as {@link #findOrderPageByProductId}.
     *
     * Counted over the lines {@code :operationId} applies to, as the page.
     */
    @Query("""
            select count(distinct po.id)
            from ProductionOrderLineItem li
            join li.productionOrder po
            left join li.productVariant pv
            where li.product.id = :productId
              and li.isActive = true
              and li.archivedAt is null
              and po.isActive = true
              and po.archivedAt is null
              and (:activeOnly = false
                   or po.status = com.aleksandarparipovic.marel_app.production_order.ProductionOrderStatus.CREATED)
              and not exists (
                   select 1 from com.aleksandarparipovic.marel_app.operation.OperationVariantOption ovo
                   where ovo.operation.id = :operationId
                     and pv.id is not null
                     and not exists (
                         select 1 from com.aleksandarparipovic.marel_app.product_variant.ProductVariantValue pvv
                         where pvv.variant.id = pv.id
                           and pvv.option.id = ovo.option.id))
            """)
    long countOrdersByProductId(@Param("productId") Long productId, @Param("activeOnly") boolean activeOnly,
                                @Param("operationId") Long operationId);

    /** The codes of the live orders in {@code status} a product is on. */
    @Query("""
            select distinct po.code
            from ProductionOrderLineItem li
            join li.productionOrder po
            where li.product.id = :productId
              and li.isActive = true
              and li.archivedAt is null
              and po.isActive = true
              and po.archivedAt is null
              and po.status = :status
            order by po.code
            """)
    List<String> findOrderCodesOfProduct(@Param("productId") Long productId,
                                         @Param("status") ProductionOrderStatus status);

    interface ProductOrderCountRow {
        Long getProductId();
        Long getOrderCount();
    }

    /**
     * How many live orders in {@code status} each product is on. ORDERS, not
     * lines — a product ordered twice on one order counts once. Products on
     * none have no row.
     */
    @Query("""
            select li.product.id as productId, count(distinct po.id) as orderCount
            from ProductionOrderLineItem li
            join li.productionOrder po
            where li.product.id in :productIds
              and li.isActive = true
              and li.archivedAt is null
              and po.isActive = true
              and po.archivedAt is null
              and po.status = :status
            group by li.product.id
            """)
    List<ProductOrderCountRow> countOrdersByProduct(@Param("productIds") Collection<Long> productIds,
                                                    @Param("status") ProductionOrderStatus status);
}
