package com.aleksandarparipovic.marel_app.product;

import com.aleksandarparipovic.marel_app.archive_event.ArchiveEntityType;
import com.aleksandarparipovic.marel_app.archive_event.ArchiveEvent;
import com.aleksandarparipovic.marel_app.archive_event.ArchiveEventService;
import com.aleksandarparipovic.marel_app.auth.PasswordConfirmationService;
import com.aleksandarparipovic.marel_app.common.ConflictException;
import com.aleksandarparipovic.marel_app.common.LikePattern;
import com.aleksandarparipovic.marel_app.display_name.DisplayNameService;
import com.aleksandarparipovic.marel_app.operation.Operation;
import com.aleksandarparipovic.marel_app.operation.OperationMapper;
import com.aleksandarparipovic.marel_app.operation.dto.OperationDto;
import com.aleksandarparipovic.marel_app.operation.repository.OperationRepository;
import com.aleksandarparipovic.marel_app.production_order.ProductionOrderStatus;
import com.aleksandarparipovic.marel_app.production_order_progress.OrderProgressService;
import com.aleksandarparipovic.marel_app.production_order_progress.dto.OrderProgress;
import com.aleksandarparipovic.marel_app.production_order_progress.dto.ProductProgress;
import com.aleksandarparipovic.marel_app.product.dto.ProductBaseRow;
import com.aleksandarparipovic.marel_app.product.dto.ProductCardDetails;
import com.aleksandarparipovic.marel_app.product.dto.ProductCreateRequest;
import com.aleksandarparipovic.marel_app.product.dto.ProductUpdateRequest;
import com.aleksandarparipovic.marel_app.product.dto.ProductOptionDto;
import com.aleksandarparipovic.marel_app.product_family.ProductFamily;
import com.aleksandarparipovic.marel_app.product_type.ProductType;
import com.aleksandarparipovic.marel_app.product_type.ProductTypeRepository;
import com.aleksandarparipovic.marel_app.product.dto.ProductWithOperationCountRow;
import com.aleksandarparipovic.marel_app.product.dto.ProductWithOperationListRow;
import com.aleksandarparipovic.marel_app.product.dto.ProductProductionOrderRow;
import com.aleksandarparipovic.marel_app.product.dto.ProductSampleOrderRow;
import com.aleksandarparipovic.marel_app.product.dto.ProductStatsRow;
import com.aleksandarparipovic.marel_app.product.repository.ProductRepository;
import com.aleksandarparipovic.marel_app.production_order_line_item.repository.ProductionOrderLineItemRepository;
import com.aleksandarparipovic.marel_app.sample_order_line_item.repository.SampleOrderLineItemRepository;
import com.aleksandarparipovic.marel_app.product.specification.ProductSpecifications;
import com.aleksandarparipovic.marel_app.search.PageableBuilder;
import com.aleksandarparipovic.marel_app.search.SearchRequest;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.JpaSort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ProductService {

    private final ProductRepository productRepository;
    private final ArchiveEventService archiveEventService;
    private final OperationRepository operationRepository;
    private final OperationMapper operationMapper;
    private final ProductMapper productMapper;
    private final ProductTypeRepository productTypeRepository;
    private final com.aleksandarparipovic.marel_app.product_family.ProductFamilyRepository productFamilyRepository;
    private final ProductionOrderLineItemRepository productionOrderLineItemRepository;
    private final SampleOrderLineItemRepository sampleOrderLineItemRepository;
    private final PasswordConfirmationService passwordConfirmation;
    private final OrderProgressService orderProgressService;
    private final OpenRequestBlockers openRequestBlockers;
    private final DisplayNameService displayNameService;
    private final ProductIdentifierGuard identifierGuard;
    private final ProductCardDetailsService cardDetailsService;
    private final com.aleksandarparipovic.marel_app.product_substitute.ProductSubstituteRepository productSubstituteRepository;
    private final com.aleksandarparipovic.marel_app.product_variant.ProductVariantRepository productVariantRepository;
    private final com.aleksandarparipovic.marel_app.variant_attribute.VariantAttributeOptionRepository variantAttributeOptionRepository;

    @Transactional
    @CacheEvict(value = "product-options", allEntries = true)
    public ProductBaseRow createProduct(ProductCreateRequest request) {
        String productName = request.getProductName().trim();

        if (productRepository.existsByProductNameIgnoreCaseAndArchivedAtIsNull(productName)) {
            throw new IllegalArgumentException("Proizvod sa ovim nazivom već postoji.");
        }

        String productCode = request.getProductCode() == null ? null : request.getProductCode().trim();
        // Live AND archived holders: the unique index covers both.
        identifierGuard.productCodeConflict(productCode, null).ifPresent(message -> {
            throw new IllegalArgumentException(message);
        });
        // V98: a substitute code is unique only within its own product, so a
        // NEW product (no substitutes yet) can never collide with one.

        String catalogNumber = blankToNull(request.getCatalogNumber());
        identifierGuard.catalogNumberConflict(catalogNumber, null).ifPresent(message -> {
            throw new IllegalArgumentException(message);
        });
        if (catalogNumber != null && productSubstituteRepository.catalogNumberTakenByAnother(catalogNumber, null)) {
            throw new IllegalArgumentException("Zamenski proizvod sa tim kataloškim brojem već postoji — kataloški broj mora biti jedinstven.");
        }

        ProductType type = resolveType(request.getProductTypeId());
        boolean internal = Boolean.TRUE.equals(request.getVirtual());
        if (type == null && request.getFamilyId() == null && !internal) {
            throw new IllegalArgumentException("Porodica je obavezna — izaberite kojoj porodici proizvod pripada.");
        }

        Product product = Product.builder()
                .productName(productName)
                .productCode(productCode == null || productCode.isBlank() ? null : productCode)
                .description(request.getDescription())
                .family(resolveFamily(request.getFamilyId()))
                .baseCode(blankToNull(request.getBaseCode()))
                .standard(blankToNull(request.getStandard()))
                .note(blankToNull(request.getNote()))
                .productGroup(groupLabel(request.getProductGroup(), null))
                .catalogNumber(catalogNumber)
                .subtype(blankToNull(request.getSubtype()))
                .supervisorName(blankToNull(request.getSupervisorName()))
                .virtual(internal)
                .active(true)
                .build();
        if (type != null) {
            // Through the setter: the type's family and code are the product's.
            product.setProductType(type);
        }

        return productMapper.toBaseRow(productRepository.save(product));
    }

    /**
     * Edit a product from its detail page, one field at a time. Null leaves a
     * field alone; a blank string clears an optional text field. The name is
     * the exception — a provided blank name is refused rather than treated as
     * "leave it", because a product without a name is not a product.
     */
    @Transactional
    @CacheEvict(value = "product-options", allEntries = true)
    public ProductBaseRow updateProduct(Long productId, ProductUpdateRequest request) {
        Product product = productRepository.findByIdAndArchivedAtIsNull(productId)
                .orElseThrow(() -> new EntityNotFoundException("Proizvod nije pronađen."));

        if (request.getProductName() != null) {
            String productName = request.getProductName().trim();
            if (productName.isEmpty()) {
                throw new IllegalArgumentException("Naziv proizvoda je obavezan.");
            }
            if (productRepository.productNameTakenByAnother(productName, productId)) {
                throw new IllegalArgumentException("Proizvod sa tim nazivom već postoji.");
            }
            product.setProductName(productName);
        }
        if (request.getProductCode() != null) {
            String productCode = blankToNull(request.getProductCode());
            identifierGuard.productCodeConflict(productCode, productId).ifPresent(message -> {
                throw new IllegalArgumentException(message);
            });
            // V98: only this product's own substitutes matter — other products may share a code.
            if (productCode != null
                    && productSubstituteRepository.codeTakenInProduct(productId, productCode, null)) {
                throw new IllegalArgumentException("Zamenski proizvod ovog proizvoda već ima taj kod — kod proizvoda mora se razlikovati od kodova njegovih zamenskih.");
            }
            product.setProductCode(productCode);
        }
        if (request.getDescription() != null) {
            product.setDescription(blankToNull(request.getDescription()));
        }
        if (request.getActive() != null) {
            product.setActive(request.getActive());
        }
        if (request.getProductTypeId() != null) {
            // 0 is the "clear it" sentinel — null already means "leave it".
            product.setProductType(request.getProductTypeId() == 0
                    ? null
                    : resolveType(request.getProductTypeId()));
        }
        if (request.getFamilyId() != null) {
            updateFamily(product, request);
        }
        if (request.getBaseCode() != null) {
            String baseCode = blankToNull(request.getBaseCode());
            if (product.getProductType() != null
                    && !java.util.Objects.equals(baseCode, product.getBaseCode())) {
                throw new IllegalArgumentException(setByType("Kod", product));
            }
            product.setBaseCode(baseCode);
        }
        if (request.getStandard() != null) {
            product.setStandard(blankToNull(request.getStandard()));
        }
        if (request.getNote() != null) {
            product.setNote(blankToNull(request.getNote()));
        }
        if (request.getProductGroup() != null) {
            product.setProductGroup(groupLabel(request.getProductGroup(), productId));
        }
        if (request.getCatalogNumber() != null) {
            String catalogNumber = blankToNull(request.getCatalogNumber());
            identifierGuard.catalogNumberConflict(catalogNumber, productId).ifPresent(message -> {
                throw new IllegalArgumentException(message);
            });
            if (catalogNumber != null
                    && productSubstituteRepository.catalogNumberTakenByAnother(catalogNumber, null)) {
                throw new IllegalArgumentException("Zamenski proizvod sa tim kataloškim brojem već postoji — kataloški broj mora biti jedinstven.");
            }
            product.setCatalogNumber(catalogNumber);
        }
        if (request.getSubtype() != null) {
            product.setSubtype(blankToNull(request.getSubtype()));
        }
        if (request.getSupervisorName() != null) {
            product.setSupervisorName(blankToNull(request.getSupervisorName()));
        }
        if (request.getVirtual() != null) {
            // Marking a product internal does not touch the orders it is
            // already on — the guard refuses NEW line items only.
            product.setVirtual(request.getVirtual());
        }

        return productMapper.toBaseRow(productRepository.save(product));
    }

    /** 0 clears the family, which only an internal product may do without. */
    private void updateFamily(Product product, ProductUpdateRequest request) {
        boolean clearing = request.getFamilyId() == 0;
        boolean internal = request.getVirtual() != null ? request.getVirtual() : product.isVirtual();
        if (clearing && !internal) {
            throw new IllegalArgumentException("Porodica je obavezna — bez nje može biti samo interni proizvod.");
        }
        ProductType type = product.getProductType();
        if (type != null && !type.getFamily().getId().equals(request.getFamilyId())) {
            throw new IllegalArgumentException(setByType("Porodicu", product));
        }
        product.setFamily(clearing ? null : resolveFamily(request.getFamilyId()));
    }

    private static String setByType(String what, Product product) {
        return "%s određuje tip „%s“ dok je proizvod u njemu. Prvo uklonite tip sa proizvoda."
                .formatted(what, product.getProductType().getName());
    }

    /** Resolve a family by id, or null when none is given. */
    private ProductFamily resolveFamily(Long familyId) {
        if (familyId == null) {
            return null;
        }
        return productFamilyRepository.findById(familyId)
                .orElseThrow(() -> new EntityNotFoundException("Porodica proizvoda nije pronađena: " + familyId));
    }

    /**
     * The group label as it is stored: blank is none, runs of spaces are one,
     * and a group other products already carry keeps THEIR spelling — two
     * spellings of one group would sort together and read as two.
     */
    private String groupLabel(String value, Long productId) {
        String label = blankToNull(value);
        if (label == null) {
            return null;
        }
        String clean = label.replaceAll("\\s+", " ");
        return productRepository.findGroupSpellings(clean, productId).stream().findFirst().orElse(clean);
    }

    /** The groups in use, for the picker and the list's filter. */
    @Transactional(readOnly = true)
    public List<ProductRepository.ProductGroupRow> getGroups() {
        return productRepository.findGroups();
    }

    /**
     * Renames a group on every product carrying it, archived ones included. A
     * new name another group already has joins the two.
     *
     * @return how many products changed
     */
    @Transactional
    public int renameGroup(String from, String to) {
        List<Product> members = productRepository.findByProductGroupIgnoreCase(from.trim());
        if (members.isEmpty()) {
            throw new EntityNotFoundException("Grupa nije pronađena: " + from);
        }
        String clean = to.trim().replaceAll("\\s+", " ");
        // Only correcting the letter case: there is no other group to take a spelling from.
        String target = clean.equalsIgnoreCase(from.trim())
                ? clean
                : productRepository.findGroupSpellings(clean, null).stream().findFirst().orElse(clean);
        members.forEach(product -> product.setProductGroup(target));
        return members.size();
    }

    /** Resolve a product type by id, or null when none is given. */
    private ProductType resolveType(Long productTypeId) {
        if (productTypeId == null) {
            return null;
        }
        return productTypeRepository.findById(productTypeId)
                .orElseThrow(() -> new EntityNotFoundException("Tip proizvoda nije pronađen: " + productTypeId));
    }

    private static String blankToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    public List<ProductOptionDto> getAllProducts(){
        // One read for every live substitute, so the picker can find a product
        // by any of its identities (V88) without an N+1 walk.
        Map<Long, List<String>> substituteCodes = productSubstituteRepository.findAllLiveActive()
                .stream()
                .collect(Collectors.groupingBy(
                        s -> s.getProduct().getId(),
                        Collectors.flatMapping(
                                s -> java.util.stream.Stream.of(s.getCode(), s.getCatalogNumber(), s.getName())
                                        .filter(java.util.Objects::nonNull),
                                Collectors.toList())));
        return productRepository.findByArchivedAtIsNullOrderByProductNameAsc()
                .stream()
                .map(p -> {
                    ProductOptionDto option = productMapper.toDtoOption(p);
                    List<String> codes = substituteCodes.get(p.getId());
                    return codes == null ? option
                            : new ProductOptionDto(option.id(), option.name(), option.isVirtual(), codes);
                })
                .toList();
    }

    /**
     * Options for a lazy dropdown: the best {@code limit} matches for what was
     * typed, or the first {@code limit} products alphabetically when nothing was.
     * The full-catalogue endpoint above stays for callers that still want it all.
     */
    @Transactional(readOnly = true)
    public List<ProductOptionDto> searchOptions(String query, int limit) {
        String q = query == null || query.isBlank()
                ? null
                : "%" + query.trim().toLowerCase(java.util.Locale.ROOT) + "%";
        return productRepository.searchOptions(q, displayNameService.viewerRoleOrEmpty(),
                        org.springframework.data.domain.PageRequest.of(0, limit))
                .stream()
                .map(productMapper::toDtoOption)
                .toList();
    }

    /** One product, for the product detail page. Archived products are not served. */
    @Transactional(readOnly = true)
    public ProductBaseRow getProduct(Long productId) {
        /*
         * Archived INCLUDED, deliberately. An archived product's page is how
         * somebody looks at it and puts it back — refusing it here made the
         * page a dead end ("Proizvod ne postoji ili je arhiviran") while the
         * restore endpoint below sat unreachable. The LISTS stay filtered;
         * only the direct look-up answers, with archivedAt saying what it is.
         */
        Product product = productRepository.findById(productId)
                .orElseThrow(() -> new EntityNotFoundException("Proizvod nije pronađen."));
        return productMapper.toBaseRow(product);
    }

    /** The sortable columns of the product page's operations table. */
    private static final Map<String, String> OPERATION_SORTS = Map.of(
            "operationName", "opName",
            "minNorm", "minNorm",
            "maxNorm", "maxNorm",
            "normDate", "normDate",
            "unitsPerProduct", "unitsPerProduct",
            // V77 — the step ("korak"); the execution order the page can show.
            "sortOrder", "sortOrder"
    );

    /**
     * The product's live operations — searched and sorted server-side, norms
     * included. With {@code optionIds} (the chosen attribute values, at most
     * one per attribute), only the operations COMPATIBLE with that choice: an
     * operation is kept unless a binding of its CONTRADICTS a chosen value —
     * a binding on an attribute the caller left open keeps the operation in,
     * because the owner's rule is "all operations that can apply". Without a
     * choice, every live operation, dead-bound included — the table is the
     * product's full registry.
     */
    @Transactional(readOnly = true)
    public List<OperationDto> getProductOperations(
            Long productId, String query, String sortBy, String direction, List<Long> optionIds) {
        requireProduct(productId);
        Sort sort = (sortBy == null || sortBy.isBlank())
                // The execution order is the page's default: step ascending
                // (Postgres puts NULL — unplaced — last for ASC), names deciding
                // inside a step so parallel operations read stably.
                ? JpaSort.unsafe(Sort.Direction.ASC, "sortOrder")
                        .and(JpaSort.unsafe(Sort.Direction.ASC, "opName"))
                        .and(JpaSort.unsafe(Sort.Direction.ASC, "id"))
                : orderSort(OPERATION_SORTS, sortBy, direction, "opName", "id");
        Map<Long, Long> chosen = chosenByAttribute(productId, optionIds);
        // The search runs over the name as the page SHOWS it — the viewer's
        // override plus the value codes in brackets („Sečenje lima (Al)") — so
        // it cannot be a LIKE over op_name; a product's operations are few.
        String needle = (query == null || query.isBlank()) ? null : query.trim().toLowerCase(Locale.ROOT);
        return operationRepository.searchByProduct(
                        productId, null, displayNameService.viewerRoleOrEmpty(), sort)
                .stream()
                .filter(operation -> needle == null || matchesShownName(operation, needle))
                .filter(operation -> chosen == null
                        || operation.getVariantBindings().stream().allMatch(binding -> {
                            Long want = chosen.get(binding.getOption().getAttribute().getId());
                            return want == null || want.equals(binding.getOption().getId());
                        }))
                .map(operationMapper::toDto)
                .toList();
    }

    /**
     * True when the fragment occurs in the operation's stored name, its
     * description, or the name shown to this viewer (override + value codes).
     */
    private boolean matchesShownName(Operation operation, String needle) {
        return containsFolded(operation.getOpName(), needle)
                || containsFolded(operation.getDescription(), needle)
                || containsFolded(displayNameService.operationName(
                        operation.getId(), operation.getOpName()), needle);
    }

    private static boolean containsFolded(String text, String needle) {
        return text != null && text.toLowerCase(Locale.ROOT).contains(needle);
    }

    /**
     * The caller's choice as attributeId → optionId, or null when nothing was
     * chosen. A value of another type's attribute, or two values of the same
     * attribute, answer 400 — not an empty page.
     */
    private Map<Long, Long> chosenByAttribute(Long productId, List<Long> optionIds) {
        if (optionIds == null || optionIds.isEmpty()) {
            return null;
        }
        Product product = productRepository.findById(productId)
                .orElseThrow(() -> new EntityNotFoundException("Proizvod nije pronađen."));
        if (product.getProductType() == null) {
            throw new IllegalArgumentException("Proizvod nema tip, pa nema ni varijantne atribute.");
        }
        Map<Long, Long> chosen = new java.util.LinkedHashMap<>();
        for (Long optionId : optionIds) {
            var option = variantAttributeOptionRepository.findById(optionId)
                    .orElseThrow(() -> new EntityNotFoundException(
                            "Vrednost atributa nije pronađena: " + optionId));
            if (!option.getAttribute().getProductType().getId()
                    .equals(product.getProductType().getId())) {
                throw new IllegalArgumentException("Vrednost ne pripada tipu ovog proizvoda.");
            }
            if (chosen.putIfAbsent(option.getAttribute().getId(), optionId) != null) {
                throw new IllegalArgumentException("Najviše jedna vrednost po atributu.");
            }
        }
        return chosen;
    }

    /**
     * The product's variants carrying EVERY chosen value — archived included,
     * because old order lines still name them. May be empty: no such
     * combination was ever ordered.
     */
    private List<Long> matchingVariantIds(Long productId, Map<Long, Long> chosen) {
        return productVariantRepository.findByProduct_IdOrderByIdAsc(productId).stream()
                .filter(variant -> {
                    Map<Long, Long> values = variant.getValues().stream()
                            .collect(Collectors.toMap(
                                    v -> v.getAttribute().getId(),
                                    v -> v.getOption().getId()));
                    return chosen.entrySet().stream()
                            .allMatch(e -> e.getValue().equals(values.get(e.getKey())));
                })
                .map(variant -> variant.getId())
                .toList();
    }

    /**
     * The sortable columns of the two order tables on the product page, by the
     * UI's field name. Whitelists, because the sort path goes into the query
     * verbatim via {@link JpaSort#unsafe} — an unknown field must answer 400,
     * not reach the database.
     */
    private static final Map<String, String> PRODUCTION_ORDER_SORTS = Map.of(
            "code", "po.code",
            "name", "po.name",
            "status", "po.status",
            "orderDate", "po.orderDate",
            "deliveryDeadline", "po.deliveryDeadline",
            "quantity", "li.quantity"
    );

    private static final Map<String, String> SAMPLE_ORDER_SORTS = Map.of(
            "name", "so.name",
            "status", "so.status",
            "creationDate", "so.creationDate",
            "deadlineDate", "so.deadlineDate",
            "quantity", "li.quantity",
            "catalogNo", "li.catalogNo"
    );

    /**
     * Production orders this product appears on — searched and sorted
     * server-side; {@code optionIds} (chosen attribute values) narrows to the
     * lines whose variant carries EVERY chosen value.
     */
    @Transactional(readOnly = true)
    public List<ProductProductionOrderRow> getProductProductionOrders(
            Long productId, String query, String sortBy, String direction, List<Long> optionIds) {
        requireProduct(productId);
        Map<Long, Long> chosen = chosenByAttribute(productId, optionIds);
        Sort sort = orderSort(PRODUCTION_ORDER_SORTS, sortBy, direction, "po.orderDate", "po.id");
        if (chosen == null) {
            return productionOrderLineItemRepository.findOrderRowsByProductId(
                    productId, toPattern(query), sort);
        }
        List<Long> variantIds = matchingVariantIds(productId, chosen);
        if (variantIds.isEmpty()) {
            return List.of();
        }
        return productionOrderLineItemRepository.findOrderRowsByProductId(
                productId, toPattern(query), true, variantIds, sort);
    }

    /**
     * Sample orders this product appears on — searched and sorted server-side;
     * {@code optionIds} narrows exactly as for production orders.
     */
    @Transactional(readOnly = true)
    public List<ProductSampleOrderRow> getProductSampleOrders(
            Long productId, String query, String sortBy, String direction, List<Long> optionIds) {
        requireProduct(productId);
        Map<Long, Long> chosen = chosenByAttribute(productId, optionIds);
        Sort sort = orderSort(SAMPLE_ORDER_SORTS, sortBy, direction, "so.creationDate", "so.id");
        if (chosen == null) {
            return sampleOrderLineItemRepository.findOrderRowsByProductId(
                    productId, toPattern(query), sort);
        }
        List<Long> variantIds = matchingVariantIds(productId, chosen);
        if (variantIds.isEmpty()) {
            return List.of();
        }
        return sampleOrderLineItemRepository.findOrderRowsByProductId(
                productId, toPattern(query), true, variantIds, sort);
    }

    private static String toPattern(String query) {
        return (query == null || query.isBlank()) ? null : LikePattern.contains(query.trim());
    }

    /**
     * The caller's sort resolved against a whitelist, with the id as the
     * tie-breaker so the order is stable. No sort asked for = newest first.
     */
    private static Sort orderSort(Map<String, String> whitelist, String sortBy,
                                  String direction, String defaultPath, String idPath) {
        Sort.Direction dir = "ASC".equalsIgnoreCase(direction) ? Sort.Direction.ASC : Sort.Direction.DESC;
        String path;
        if (sortBy == null || sortBy.isBlank()) {
            path = defaultPath;
            dir = Sort.Direction.DESC;
        } else {
            path = whitelist.get(sortBy);
            if (path == null) {
                throw new IllegalArgumentException("Nepoznata kolona za sortiranje: " + sortBy);
            }
        }
        return JpaSort.unsafe(dir, path).and(JpaSort.unsafe(Sort.Direction.DESC, idPath));
    }

    /**
     * Why this product cannot be archived right now, as sentences the modal can
     * print. An empty list means it may be archived.
     *
     * <p>Two rules stand in the way, the same two the operation-level check
     * applies. An OPEN request — a razrada or a manufacturing-time request that
     * is waiting or claimed — pins the product (see {@link OpenRequestBlockers}).
     * And no UNDELIVERED production order may still owe pieces of this product:
     * a delivered or cancelled order never blocks, an open one blocks until every
     * operation its razrada asks of this product is fully done. An undelivered
     * order with no razrada for the product also blocks — with nothing agreed
     * to measure against, "unknown" is not "finished". Sample orders do not
     * block: work is never logged against them, so they owe nothing measurable.
     */
    @Transactional(readOnly = true)
    public List<String> getArchiveBlockers(Long productId) {
        requireProduct(productId);
        List<String> blockers = new ArrayList<>(openRequestBlockers.forProduct(productId));

        List<ProductProductionOrderRow> undelivered = productionOrderLineItemRepository
                .findOrderRowsByProductId(productId, null,
                        JpaSort.unsafe(Sort.Direction.DESC, "po.orderDate"))
                .stream()
                // Delivered and cancelled are both terminal: neither owes anything.
                .filter(order -> order.status() != ProductionOrderStatus.DELIVERED
                        && order.status() != ProductionOrderStatus.CANCELLED)
                .toList();
        if (undelivered.isEmpty()) {
            return blockers;
        }

        Map<Long, OrderProgress> progressByOrder = orderProgressService.forOrders(
                undelivered.stream().map(ProductProductionOrderRow::orderId).toList());

        for (ProductProductionOrderRow order : undelivered) {
            OrderProgress progress = progressByOrder.get(order.orderId());
            ProductProgress mine = progress == null ? null
                    : progress.products().stream()
                            .filter(product -> productId.equals(product.productId()))
                            .findFirst()
                            .orElse(null);
            if (mine == null) {
                blockers.add("Nalog %s nije isporučen, a nema razradu za ovaj proizvod — završenost ne može da se utvrdi"
                        .formatted(order.code()));
            } else if (mine.wholeProductsDone() < mine.requiredProducts()) {
                blockers.add("Nalog %s nije isporučen: završeno %d od %d komada"
                        .formatted(order.code(), mine.wholeProductsDone(), mine.requiredProducts()));
            }
        }

        return blockers;
    }

    /**
     * Archives a product, with the caller's password as the signature under
     * the action. The product's live operations go with it, marked
     * {@code archivedByProduct} so a restore knows which ones to bring back —
     * an operation archived on its own stays archived either way.
     */
    @Transactional
    @CacheEvict(value = "product-options", allEntries = true)
    public void archiveProduct(Long productId, String password, Authentication authentication) {
        passwordConfirmation.confirm(authentication, password);

        Product product = productRepository.findByIdAndArchivedAtIsNull(productId)
                .orElseThrow(() -> new EntityNotFoundException("Proizvod nije pronađen."));

        List<String> blockers = getArchiveBlockers(productId);
        if (!blockers.isEmpty()) {
            throw new ConflictException(
                    "Proizvod se ne može arhivirati dok postoje otvoreni zahtevi ili nezavršeni nalozi: "
                            + String.join("; ", blockers));
        }

        archive(product, null);
    }

    /** The reason a product's archive event carries when its TYPE took it down. */
    public static final String ARCHIVED_WITH_TYPE = "Arhiviran uz tip proizvoda";

    /**
     * Why a type's live products cannot follow it into the archive: any open
     * request, and ANY order still open — stricter than archiving one product,
     * which lets an order go whose quantity is already made.
     */
    @Transactional(readOnly = true)
    public List<String> typeArchiveBlockers(Long productTypeId) {
        return cascadeBlockers(liveOfType(productTypeId));
    }

    /** The same, for every live product of a family — in a type or directly in it. */
    @Transactional(readOnly = true)
    public List<String> familyArchiveBlockers(Long familyId) {
        return cascadeBlockers(liveOfFamily(familyId));
    }

    private List<String> cascadeBlockers(List<Product> products) {
        List<String> blockers = new ArrayList<>();
        for (Product product : products) {
            List<String> orders = productionOrderLineItemRepository
                    .findOrderCodesOfProduct(product.getId(), ProductionOrderStatus.CREATED);
            if (!orders.isEmpty()) {
                blockers.add("%s je na aktivnim nalozima: %s"
                        .formatted(product.getProductName(), String.join(", ", orders)));
            }
            for (String request : openRequestBlockers.forProduct(product.getId())) {
                blockers.add("%s: %s".formatted(product.getProductName(), request));
            }
        }
        return blockers;
    }

    /**
     * The product half of archiving a type. No password and no check of its own:
     * {@code ProductTypeService} has done both, in the same transaction.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    @CacheEvict(value = "product-options", allEntries = true)
    public void archiveAllOfType(Long productTypeId) {
        liveOfType(productTypeId).forEach(product -> archive(product, ARCHIVED_WITH_TYPE));
    }

    /** Wakes exactly the products the type's archive took down, not the ones archived on their own. */
    @Transactional(propagation = Propagation.MANDATORY)
    @CacheEvict(value = "product-options", allEntries = true)
    public void restoreAllArchivedWithType(Long productTypeId) {
        List<Long> archived = productRepository.findByProductType_IdOrderByProductNameAsc(productTypeId).stream()
                .filter(Product::isArchived)
                .map(Product::getId)
                .toList();
        archiveEventService.lastArchivedFor(ArchiveEntityType.PRODUCT, archived, ARCHIVED_WITH_TYPE)
                .forEach(this::restoreProduct);
    }

    @Transactional(readOnly = true)
    public long countLiveOfType(Long productTypeId) {
        return liveOfType(productTypeId).size();
    }

    /** The reason a product's archive event carries when its FAMILY took it down directly. */
    public static final String ARCHIVED_WITH_FAMILY = "Arhiviran uz porodicu proizvoda";

    /**
     * Archives what is still live in a family. {@code ProductFamilyService} has
     * checked the password and the blockers, and its types went first with
     * their own products.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    @CacheEvict(value = "product-options", allEntries = true)
    public void archiveAllOfFamily(Long familyId) {
        liveOfFamily(familyId).forEach(product -> archive(product, ARCHIVED_WITH_FAMILY));
    }

    /** Wakes exactly the products the family's archive took down directly. */
    @Transactional(propagation = Propagation.MANDATORY)
    @CacheEvict(value = "product-options", allEntries = true)
    public void restoreAllArchivedWithFamily(Long familyId) {
        List<Long> archived = productRepository.findByFamily_IdOrderByProductNameAsc(familyId).stream()
                .filter(Product::isArchived)
                .map(Product::getId)
                .toList();
        archiveEventService.lastArchivedFor(ArchiveEntityType.PRODUCT, archived, ARCHIVED_WITH_FAMILY)
                .forEach(this::restoreProduct);
    }

    @Transactional(readOnly = true)
    public long countLiveOfFamily(Long familyId) {
        return liveOfFamily(familyId).size();
    }

    private List<Product> liveOfFamily(Long familyId) {
        return productRepository.findByFamily_IdAndArchivedAtIsNullOrderByProductNameAsc(familyId);
    }

    private List<Product> liveOfType(Long productTypeId) {
        return productRepository.findByProductType_IdAndArchivedAtIsNullOrderByProductNameAsc(productTypeId);
    }

    /** The product and its live operations, marked so a restore brings back exactly those. */
    private void archive(Product product, String reason) {
        for (Operation operation : operationRepository.findByProductIdAndArchivedAtIsNull(product.getId())) {
            operation.archive();
            operation.setArchivedByProduct(true);
        }
        product.archive();
        archiveEventService.record(ArchiveEntityType.PRODUCT, product.getId(),
                ArchiveEvent.Action.ARCHIVE, reason);
    }

    /** Brings an archived product back, together with the operations its archive took down. */
    @Transactional
    @CacheEvict(value = "product-options", allEntries = true)
    public void restoreProduct(Long productId) {
        Product product = productRepository.findById(productId)
                .orElseThrow(() -> new EntityNotFoundException("Proizvod nije pronađen."));
        if (!product.isArchived()) {
            return;
        }
        product.reactivate();
        for (Operation operation : operationRepository.findByProductIdAndArchivedByProductTrue(productId)) {
            operation.reactivate();
            operation.setArchivedByProduct(false);
        }
        archiveEventService.record(ArchiveEntityType.PRODUCT, productId,
                ArchiveEvent.Action.RESTORE, null);
    }

    /**
     * A missing product must answer 404 rather than an empty list — an empty
     * list means "this product is on no orders", which is a different fact.
     */
    private void requireProduct(Long productId) {
        // Existence, not liveness: the archived product's page still lists
        // its operations and orders — greyed, but readable.
        if (!productRepository.existsById(productId)) {
            throw new EntityNotFoundException("Proizvod nije pronađen.");
        }
    }

    /** The product board's KPI figures — one request for the whole page. */
    @Transactional(readOnly = true)
    public ProductStatsRow getStats() {
        long total = productRepository.countByArchivedAtIsNull();
        long active = productRepository.countByArchivedAtIsNullAndActiveTrue();
        long withoutOperations = productRepository.countWithoutLiveOperations();
        long totalOperations = productRepository.countLiveOperations();
        return new ProductStatsRow(total, active, total - active, withoutOperations, totalOperations);
    }

    public Page<ProductWithOperationListRow> searchAll(SearchRequest request) {

        Specification<Product> specification =
                ProductSpecifications.fromSearchRequest(request);

        Pageable pageable = PageableBuilder.from(request);

        Page<ProductWithOperationCountRow> page =
                productRepository.searchWithProjection(
                        specification,
                        pageable,
                        ProductWithOperationCountRow.class
                );

        // The projection writes standard names; the viewer sees their role's own.
        page.forEach(row -> row.setProductName(
                displayNameService.productName(row.getProductId(), row.getProductName())));

        List<Long> productIds = page.getContent()
                .stream()
                .map(ProductWithOperationCountRow::getProductId)
                .toList();

        Map<Long, List<OperationDto>> grouped =
                operationRepository
                        .findByProductIdInAndArchivedAtIsNull(productIds)
                        .stream()
                        .map(operationMapper::toDto)
                        .collect(Collectors.groupingBy(OperationDto::getProductId));

        Map<Long, ProductCardDetails> cardDetails = cardDetailsService.forProducts(productIds);

        List<ProductWithOperationListRow> enriched =
                page.getContent()
                        .stream()
                        .map(row -> new ProductWithOperationListRow(
                                row,
                                grouped.getOrDefault(row.getProductId(), List.of()),
                                cardDetails.get(row.getProductId())
                        ))
                        .toList();


        return new PageImpl<>(
                enriched,
                pageable,
                page.getTotalElements()
        );
    }
}
