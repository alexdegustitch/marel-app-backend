package com.aleksandarparipovic.marel_app.operation.repository;

import com.aleksandarparipovic.marel_app.operation.Operation;
import com.aleksandarparipovic.marel_app.operation.dto.OperationWithProductInfoRow;
import com.aleksandarparipovic.marel_app.operation.specification.OperationSpecifications;
import com.aleksandarparipovic.marel_app.product.Product;
import com.aleksandarparipovic.marel_app.search.JoinManager;
import com.aleksandarparipovic.marel_app.search.SearchRequest;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.TypedQuery;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Order;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import org.hibernate.query.criteria.HibernateCriteriaBuilder;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.List;

@Repository
public class OperationRepositoryImpl implements OperationRepositoryCustom {

    @PersistenceContext
    private EntityManager em;

    @Override
    public <T> Page<T> searchWithProjection(
            Specification<Operation> specification,
            Pageable pageable,
            Class<T> projectionType
    ) {
        CriteriaBuilder cb = em.getCriteriaBuilder();
        CriteriaQuery<T> query = cb.createQuery(projectionType);
        Root<Operation> root = query.from(Operation.class);
        JoinManager<Operation> joinManager = new JoinManager<>(root);

        if (specification != null) {
            Predicate predicate = specification.toPredicate(root, query, cb);
            if (predicate != null) {
                query.where(predicate);
            }
        }

        Expression<Long> productCountExpression = productCountExpression(query, cb, root);

        if (projectionType.equals(OperationWithProductInfoRow.class)) {
            query.select(cb.construct(
                    projectionType,
                    root.get("id"),
                    productJoin(joinManager, cb).get("id"),
                    root.get("opName"),
                    productJoin(joinManager, cb).get("productName"),
                    productJoin(joinManager, cb).get("subtype"),
                    root.get("minNorm"),
                    root.get("maxNorm"),
                    root.get("unitsPerProduct"),
                    root.get("normDate"),
                    joinManager.join("workCodeCategory", JoinType.LEFT).get("id"),
                    productCountExpression,
                    productJoin(joinManager, cb).get("catalogNumber"),
                    root.get("temporary"),
                    root.get("standalone"),
                    root.get("description")
            ));
        } else {
            throw new UnsupportedOperationException("Unsupported projection type " + projectionType.getName());
        }

        applySorting(query, cb, joinManager, root, pageable.getSort(), productCountExpression);

        TypedQuery<T> typedQuery = em.createQuery(query);
        typedQuery.setFirstResult((int) pageable.getOffset());
        typedQuery.setMaxResults(pageable.getPageSize());
        List<T> content = typedQuery.getResultList();

        long total = count(specification, cb);
        return new PageImpl<>(content, pageable, total);
    }

    @Override
    public Page<OperationWithProductInfoRow> searchNative(SearchRequest request, Pageable pageable) {
        Specification<Operation> specification = OperationSpecifications.fromSearchRequest(request);
        return searchWithProjection(specification, pageable, OperationWithProductInfoRow.class);
    }

    private void applySorting(
            CriteriaQuery<?> query,
            CriteriaBuilder cb,
            JoinManager<Operation> joinManager,
            Root<Operation> root,
            Sort sort,
            Expression<Long> productCountExpression
    ) {
        if (sort == null || sort.isUnsorted()) {
            query.orderBy(cb.asc(productJoin(joinManager, cb).get("id")), cb.asc(root.get("id")));
            return;
        }

        /*
         * Missing values sort LAST, in both directions.
         *
         * An operation with no norm, no norm date or no quantity is not a small
         * value — it is an absent one, and a screen sorting by that column asks
         * "which operations have the highest/lowest X", never "where do the
         * blanks fall". Databases disagree by default (PostgreSQL puts NULLs
         * last ascending and FIRST descending), so the precedence is stated.
         *
         * It is stated through Hibernate's own `asc(expr, nullsFirst)` rather
         * than an added `CASE WHEN ... IS NULL` order key: this query is a
         * SELECT DISTINCT, and PostgreSQL rejects any ORDER BY expression that
         * is not in the select list — the CASE version failed on every sort.
         */
        HibernateCriteriaBuilder hcb = (HibernateCriteriaBuilder) cb;

        List<Order> orders = new ArrayList<>();
        for (Sort.Order order : sort) {
            Expression<?> sortExpression = resolveSortPath(root, cb, joinManager, order.getProperty(), productCountExpression);
            orders.add(order.isAscending()
                    ? hcb.asc(sortExpression, false)
                    : hcb.desc(sortExpression, false));
        }

        /*
         * A stable last key. Without it, rows that tie on the sorted column (a
         * dozen operations all at norm 40) may come back in a different order
         * per query, and with server-side paging the same row can appear on two
         * pages while another never appears at all. `id` is in the select list,
         * so DISTINCT accepts it.
         */
        orders.add(cb.asc(root.get("id")));
        query.orderBy(orders);
    }

    private Expression<?> resolveSortPath(
            Root<Operation> root,
            CriteriaBuilder cb,
            JoinManager<Operation> joinManager,
            String property,
            Expression<Long> productCountExpression
    ) {
        return switch (property) {
            case "id", "operationId" -> root.get("id");
            case "operationName" -> root.get("opName");
            case "minNorm" -> root.get("minNorm");
            case "maxNorm" -> root.get("maxNorm");
            case "unitsPerProduct" -> root.get("unitsPerProduct");
            case "normDate" -> root.get("normDate");
            case "productName" -> productJoin(joinManager, cb).get("productName");
            case "productId" -> productJoin(joinManager, cb).get("id");
            case "productCount" -> productCountExpression;
            default -> root.get(property);
        };
    }

    private long count(Specification<Operation> specification, CriteriaBuilder cb) {
        CriteriaQuery<Long> countQuery = cb.createQuery(Long.class);
        Root<Operation> countRoot = countQuery.from(Operation.class);

        if (specification != null) {
            Predicate predicate = specification.toPredicate(countRoot, countQuery, cb);
            if (predicate != null) {
                countQuery.where(predicate);
            }
        }

        countQuery.select(cb.countDistinct(countRoot));
        return em.createQuery(countQuery).getSingleResult();
    }

    private static Join<Operation, Product> productJoin(
            JoinManager<Operation> joinManager,
            CriteriaBuilder cb
    ) {
        // No archived condition on the join: a LIVE operation never has an
        // archived product (they archive together), and an ARCHIVED operation
        // listed by the "Arhivirani" view must still name the product it
        // belonged to — a null there would read as data loss.
        return joinManager.join("product", JoinType.LEFT);
    }

    private Expression<Long> productCountExpression(
            CriteriaQuery<?> query,
            CriteriaBuilder cb,
            Root<Operation> root
    ) {
        Subquery<Long> subquery = query.subquery(Long.class);
        Root<Operation> subRoot = subquery.from(Operation.class);
        subquery.select(cb.count(subRoot));
        subquery.where(
                cb.equal(subRoot.get("product"), root.get("product")),
                cb.isNull(subRoot.get("archivedAt"))
        );
        return subquery;
    }
}
