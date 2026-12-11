package com.aleksandarparipovic.marel_app.product;

import com.aleksandarparipovic.marel_app.image.ImageRepository;
import com.aleksandarparipovic.marel_app.product.dto.ProductCardDetails;
import com.aleksandarparipovic.marel_app.product.repository.ProductRepository;
import com.aleksandarparipovic.marel_app.product_substitute.ProductSubstitute;
import com.aleksandarparipovic.marel_app.product_substitute.ProductSubstituteRepository;
import com.aleksandarparipovic.marel_app.production_order.ProductionOrderStatus;
import com.aleksandarparipovic.marel_app.production_order_line_item.repository.ProductionOrderLineItemRepository;
import com.aleksandarparipovic.marel_app.variant_attribute.VariantAttributeRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Gathers {@link ProductCardDetails} for one page of the catalogue.
 *
 * <p>One query per KIND of fact, never per product: a page of 96 cards costs
 * the same five reads as a page of one.
 */
@Service
@RequiredArgsConstructor
public class ProductCardDetailsService {

    private final ProductRepository productRepository;
    private final ImageRepository imageRepository;
    private final ProductionOrderLineItemRepository lineItemRepository;
    private final ProductSubstituteRepository substituteRepository;
    private final VariantAttributeRepository attributeRepository;

    /** Keyed by product id; every asked-for product that exists has an entry. */
    @Transactional(readOnly = true)
    public Map<Long, ProductCardDetails> forProducts(Collection<Long> productIds) {
        if (productIds.isEmpty()) {
            return Map.of();
        }

        List<ProductRepository.CatalogPlaceRow> places = productRepository.findCatalogPlaces(productIds);

        // Starred first, then by order — so the first row per product is its photo.
        Map<Long, Long> imageByProduct = new HashMap<>();
        imageRepository.findProductImagesBestFirst(productIds)
                .forEach(row -> imageByProduct.putIfAbsent(row.getProductId(), row.getFileId()));

        Map<Long, Long> ordersByProduct = lineItemRepository
                .countOrdersByProduct(productIds, ProductionOrderStatus.CREATED).stream()
                .collect(Collectors.toMap(
                        ProductionOrderLineItemRepository.ProductOrderCountRow::getProductId,
                        ProductionOrderLineItemRepository.ProductOrderCountRow::getOrderCount));

        LocalDate today = LocalDate.now();
        Map<Long, List<ProductCardDetails.Substitute>> substitutesByProduct = substituteRepository
                .findLiveActiveByProductIds(productIds).stream()
                .filter(substitute -> substitute.validOn(today))
                .collect(Collectors.groupingBy(
                        substitute -> substitute.getProduct().getId(),
                        Collectors.mapping(ProductCardDetailsService::toSubstitute, Collectors.toList())));

        Set<Long> typeIds = places.stream()
                .map(ProductRepository.CatalogPlaceRow::getProductTypeId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, List<ProductCardDetails.VariantAttributeName>> attributesByType = variantAttributesByType(typeIds);

        Map<Long, Long> imageByType = new HashMap<>();
        if (!typeIds.isEmpty()) {
            imageRepository.findTypeImagesBestFirst(typeIds)
                    .forEach(row -> imageByType.putIfAbsent(row.getProductTypeId(), row.getFileId()));
        }

        return places.stream().collect(Collectors.toMap(
                ProductRepository.CatalogPlaceRow::getProductId,
                place -> new ProductCardDetails(
                        place.getProductTypeId(),
                        place.getProductTypeCode(),
                        place.getFamilyId(),
                        imageByProduct.get(place.getProductId()),
                        place.getProductTypeId() == null ? null : imageByType.get(place.getProductTypeId()),
                        ordersByProduct.getOrDefault(place.getProductId(), 0L),
                        substitutesByProduct.getOrDefault(place.getProductId(), List.of()),
                        place.getProductTypeId() == null
                                ? List.of()
                                : attributesByType.getOrDefault(place.getProductTypeId(), List.of()))));
    }

    /** The rows arrive in display order, and grouping keeps it. */
    private Map<Long, List<ProductCardDetails.VariantAttributeName>> variantAttributesByType(
            Collection<Long> typeIds) {
        if (typeIds.isEmpty()) {
            return Map.of();
        }
        return attributeRepository.findLiveByTypeIds(typeIds).stream()
                .collect(Collectors.groupingBy(
                        VariantAttributeRepository.TypeAttributeRow::getProductTypeId,
                        Collectors.mapping(
                                row -> new ProductCardDetails.VariantAttributeName(
                                        row.getAttributeId(), row.getAttributeName()),
                                Collectors.toList())));
    }

    private static ProductCardDetails.Substitute toSubstitute(ProductSubstitute substitute) {
        return new ProductCardDetails.Substitute(
                substitute.getId(), substitute.getName(), substitute.getCode(), substitute.getCatalogNumber());
    }
}
