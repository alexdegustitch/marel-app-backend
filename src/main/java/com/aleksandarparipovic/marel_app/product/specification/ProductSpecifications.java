package com.aleksandarparipovic.marel_app.product.specification;

import com.aleksandarparipovic.marel_app.operation.Operation;
import com.aleksandarparipovic.marel_app.product.Product;
import com.aleksandarparipovic.marel_app.product.ProductFieldMapper;
import com.aleksandarparipovic.marel_app.search.SearchRequest;
import com.aleksandarparipovic.marel_app.search.SearchSpecification;
import jakarta.persistence.criteria.Subquery;
import org.springframework.data.jpa.domain.Specification;

import java.util.List;

public final class ProductSpecifications {

    /**
     * The virtual filter the board's "Bez operacija" tile sends. It is not a
     * column, so the generic field mapper cannot answer it — it is lifted out
     * of the request here and translated into an EXISTS predicate instead.
     */
    private static final String HAS_OPERATIONS_FIELD = "hasOperations";

    /** Filters by the EFFECTIVE group (stored label, else the product's own name). */
    private static final String GROUP_FIELD = "productGroup";

    private static final ProductFieldMapper FIELD_MAPPER = new ProductFieldMapper();

    private ProductSpecifications() {
    }

    public static Specification<Product> fromSearchRequest(SearchRequest request) {
        Specification<Product> spec = Specification.where(
                Boolean.TRUE.equals(request.getArchivedOnly()) ? archived() : notArchived());

        Object hasOperations = extractFilter(request, HAS_OPERATIONS_FIELD);
        if (hasOperations != null) {
            spec = spec.and(hasLiveOperations(Boolean.parseBoolean(String.valueOf(hasOperations))));
        }
        Object group = extractFilter(request, GROUP_FIELD);
        if (group != null) {
            spec = spec.and(inGroup(String.valueOf(group)));
        }

        return spec.and(new SearchSpecification<>(request, FIELD_MAPPER));
    }

    public static Specification<Product> notArchived() {
        return (root, query, cb) -> cb.isNull(root.get("archivedAt"));
    }

    public static Specification<Product> archived() {
        return (root, query, cb) -> cb.isNotNull(root.get("archivedAt"));
    }

    /** In the group {@code name}: carries that label, or carries none and is called that itself. */
    private static Specification<Product> inGroup(String name) {
        return (root, query, cb) -> cb.equal(
                cb.lower(cb.<String>coalesce(root.get("productGroup"), root.get("productName"))),
                cb.lower(cb.literal(name.trim())));
    }

    /**
     * Whether the product has any live operation. An EXISTS subquery rather
     * than a join predicate, so it works identically in the projection query
     * (which already left-joins operations for the count) and the count query
     * (which joins nothing).
     */
    private static Specification<Product> hasLiveOperations(boolean has) {
        return (root, query, cb) -> {
            Subquery<Long> sub = query.subquery(Long.class);
            var op = sub.from(Operation.class);
            sub.select(op.get("id")).where(
                    cb.equal(op.get("product"), root),
                    cb.isNull(op.get("archivedAt"))
            );
            return has ? cb.exists(sub) : cb.not(cb.exists(sub));
        };
    }

    /**
     * Pulls a virtual filter out of the request so the generic
     * SearchSpecification never sees a field it would reject. The request is
     * a per-call DTO, so trimming its filter list in place is safe.
     */
    private static Object extractFilter(SearchRequest request, String field) {
        if (request == null || request.getFilters() == null) return null;

        Object value = null;
        List<SearchRequest.FilterField> remaining = new java.util.ArrayList<>();
        for (SearchRequest.FilterField filter : request.getFilters()) {
            if (filter != null && field.equals(filter.getField())) {
                value = filter.getValue();
            } else {
                remaining.add(filter);
            }
        }
        request.setFilters(remaining);
        return value;
    }
}
