package com.aleksandarparipovic.marel_app.operation;

import com.aleksandarparipovic.marel_app.archive_event.ArchiveEntityType;
import com.aleksandarparipovic.marel_app.archive_event.ArchiveEvent;
import com.aleksandarparipovic.marel_app.archive_event.ArchiveEventService;
import com.aleksandarparipovic.marel_app.common.ConflictException;
import com.aleksandarparipovic.marel_app.common.WrongPasswordException;
import com.aleksandarparipovic.marel_app.display_name.DisplayNameService;
import com.aleksandarparipovic.marel_app.operation.dto.*;
import com.aleksandarparipovic.marel_app.operation.repository.OperationRepository;
import com.aleksandarparipovic.marel_app.operation.specification.OperationSpecifications;
import com.aleksandarparipovic.marel_app.operation_norm_version.OperationNormInForceService;
import com.aleksandarparipovic.marel_app.operation_norm_version.OperationNormVersionRepository;
import com.aleksandarparipovic.marel_app.product.Product;
import com.aleksandarparipovic.marel_app.product.repository.ProductRepository;
import com.aleksandarparipovic.marel_app.product_variant.ProductVariant;
import com.aleksandarparipovic.marel_app.variant_attribute.VariantAttributeOption;
import com.aleksandarparipovic.marel_app.work_code.WorkCodeCategory;
import com.aleksandarparipovic.marel_app.work_code.repository.WorkCodeCategoryRepository;
import com.aleksandarparipovic.marel_app.search.PageableBuilder;
import com.aleksandarparipovic.marel_app.search.SearchRequest;
import com.aleksandarparipovic.marel_app.user.User;
import com.aleksandarparipovic.marel_app.user.UserRepository;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class OperationService {

    private final OperationRepository operationRepository;
    private final ArchiveEventService archiveEventService;
    private final ProductRepository productRepository;
    private final WorkCodeCategoryRepository workCodeCategoryRepository;
    private final OperationMapper operationMapper;
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final OperationDetailService operationDetailService;
    private final OperationNormInForceService normInForce;
    private final OperationNormVersionRepository normVersionRepository;
    private final DisplayNameService displayNameService;
    private final com.aleksandarparipovic.marel_app.product_type_operation.ProductTypeOperationRepository productTypeOperationRepository;
    private final com.aleksandarparipovic.marel_app.product_variant.ProductVariantRepository productVariantRepository;
    private final com.aleksandarparipovic.marel_app.variant_attribute.VariantAttributeOptionRepository variantAttributeOptionRepository;
    private final com.aleksandarparipovic.marel_app.operation.repository.OperationDependencyRepository operationDependencyRepository;
    private final com.aleksandarparipovic.marel_app.operation.repository.OperationGroupRepository operationGroupRepository;
    private final OperationNameSync operationNameSync;
    /** Codes shown beside the name, e.g. Livenje (GEO) — dropped when a binding changes. */
    private final OperationValueCodes operationValueCodes;

    private WorkCodeCategory resolveWorkCodeCategory(Long id) {
        if (id == null) {
            return null;
        }
        return workCodeCategoryRepository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Kategorija rada nije pronađena."));
    }


    @Transactional(readOnly = true)
    public List<OperationBasicInfoDto> getAllOperationsForProduct(Long id, LocalDate date, Long attributeOptionId){
        /*
         * The karton's view: with no filter, EVERY operation of the product,
         * bound or not; with one attribute value, the unbound plus those bound
         * exactly to it.
         *
         * Vlasnik 2026-12-09: work is recorded for any value, also one no live
         * variant carries yet. Variants are made by orders (find-or-create on
         * the line), so hiding "dead-bound" operations here (SPEC 5.1) meant a
         * value that was never on an order could not be logged at all — not
         * even through the filter, whose choices come from this list. The DTO
         * list below keeps the SPEC 5.1 rule for the other screens.
         */
        // Step order (korak), unplaced last — the karton picker partitions this
        // list by the order's variants and keeps the order inside each part.
        return operationRepository.findActiveOrArchivedAfterDate(id, date.atStartOfDay().atOffset(ZoneOffset.UTC))
                .stream()
                .sorted(STEP_ORDER)
                .filter(operation -> {
                    List<OperationVariantOption> bindings = operation.getVariantBindings();
                    if (bindings.isEmpty() || attributeOptionId == null) {
                        return true;
                    }
                    return bindings.stream().anyMatch(b -> b.getOption().getId().equals(attributeOptionId));
                })
                .map(operationMapper::toBasicDto)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<OperationDto> getAllOperationsForProductDto(Long id, LocalDate date,
                                                            Long variantId, Long attributeOptionId) {
        return getAllOperationsForProductDto(id, date, variantId, attributeOptionId, null, false);
    }

    /**
     * The manufacturing-time calculator's reading (vlasnik 2026-12-09):
     * {@code everyOperation} drops the SPEC 5.1 "dead-bound" hiding — with no
     * choice the calculator shows EVERY live operation of the product, and the
     * chosen attribute values then narrow it. {@code optionIds} is the same
     * COMPATIBILITY rule as the product page: an operation stays unless one
     * of its bindings contradicts a chosen value; a binding on an attribute
     * left open keeps it. Always in step order (korak), unplaced last.
     */
    @Transactional(readOnly = true)
    public List<OperationDto> getAllOperationsForProductDto(Long id, LocalDate date,
                                                            Long variantId, Long attributeOptionId,
                                                            List<Long> optionIds, boolean everyOperation) {
        // One query for the whole product, not one per operation: the flag lives
        // on the norm version, and the caller draws every operation of a product.
        Set<Long> temporaryNorms = new HashSet<>(normVersionRepository.findOperationIdsWithTemporaryNorm(id));

        /*
         * V77 — which operations the caller may see is a question about the
         * BINDING. With a variant: its option values decide. With one attribute
         * value (the karton filter): that value decides. With neither: an
         * operation bound to a value NO live variant carries is "dead" and is
         * not offered — it waits for such a variant to exist (SPEC 5.1).
         */
        Set<Long> allowedOptionIds = null;
        if (variantId != null) {
            ProductVariant variant = productVariantRepository.findWithValuesById(variantId)
                    .orElseThrow(() -> new EntityNotFoundException("Varijanta nije pronađena: " + variantId));
            if (!variant.getProduct().getId().equals(id)) {
                throw new IllegalArgumentException("Varijanta ne pripada ovom proizvodu.");
            }
            allowedOptionIds = variant.getValues().stream()
                    .map(v -> v.getOption().getId())
                    .collect(java.util.stream.Collectors.toSet());
        } else if (attributeOptionId == null && !everyOperation
                && (optionIds == null || optionIds.isEmpty())) {
            allowedOptionIds = productVariantRepository
                    .findByProduct_IdAndArchivedAtIsNullOrderByIdAsc(id)
                    .stream()
                    .flatMap(v -> v.getValues().stream())
                    .map(v -> v.getOption().getId())
                    .collect(java.util.stream.Collectors.toSet());
        }
        final Set<Long> allowed = allowedOptionIds;
        final Map<Long, Long> chosen = chosenByAttribute(id, variantId == null ? optionIds : null);

        return operationRepository.findActiveOrArchivedAfterDate(id, date.atStartOfDay().atOffset(ZoneOffset.UTC))
                .stream()
                .sorted(STEP_ORDER)
                .filter(operation -> {
                    List<OperationVariantOption> bindings = operation.getVariantBindings();
                    if (bindings.isEmpty()) {
                        return true; // product-level: applies to every variant
                    }
                    if (chosen != null) {
                        return bindings.stream().allMatch(b -> {
                            Long want = chosen.get(b.getOption().getAttribute().getId());
                            return want == null || want.equals(b.getOption().getId());
                        });
                    }
                    if (attributeOptionId != null) {
                        return bindings.stream()
                                .anyMatch(b -> b.getOption().getId().equals(attributeOptionId));
                    }
                    if (allowed == null) {
                        return true; // everyOperation, nothing chosen
                    }
                    return bindings.stream().allMatch(b -> allowed.contains(b.getOption().getId()));
                })
                .map(operation -> {
                    OperationDto dto = operationMapper.toDto(operation);
                    dto.setNormTemporary(temporaryNorms.contains(operation.getId()));
                    return dto;
                })
                .toList();
    }

    /** Korak ascending, unplaced (null) last; the name then the id decide inside a step. */
    private static final java.util.Comparator<Operation> STEP_ORDER = java.util.Comparator
            .comparing(Operation::getSortOrder, java.util.Comparator.nullsLast(java.util.Comparator.naturalOrder()))
            .thenComparing(Operation::getOpName, java.util.Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER))
            .thenComparing(Operation::getId);

    /**
     * The chosen values as attributeId → optionId; null when nothing was
     * chosen. A value of another type's attribute, or two values of one
     * attribute, answer 400 rather than a quietly wrong list.
     */
    private Map<Long, Long> chosenByAttribute(Long productId, List<Long> optionIds) {
        if (optionIds == null || optionIds.isEmpty()) {
            return null;
        }
        var product = productRepository.findById(productId)
                .orElseThrow(() -> new EntityNotFoundException("Proizvod nije pronađen."));
        if (product.getProductType() == null) {
            throw new IllegalArgumentException("Proizvod nema tip, pa nema ni varijantne atribute.");
        }
        Long typeId = product.getProductType().getId();
        Map<Long, Long> chosen = new java.util.LinkedHashMap<>();
        for (Long optionId : optionIds) {
            var option = variantAttributeOptionRepository.findById(optionId)
                    .orElseThrow(() -> new EntityNotFoundException(
                            "Vrednost atributa nije pronađena: " + optionId));
            if (!option.getAttribute().getProductType().getId().equals(typeId)) {
                throw new IllegalArgumentException("Vrednost ne pripada tipu ovog proizvoda.");
            }
            if (chosen.putIfAbsent(option.getAttribute().getId(), optionId) != null) {
                throw new IllegalArgumentException("Najviše jedna vrednost po atributu.");
            }
        }
        return chosen;
    }

    /**
     * The live operations carrying one work code category, by CODE.
     *
     * <p>For the full-day absences: a whole shift nobody came in is drawn as a
     * single operation across it, and the factory keeps one operation per
     * category for exactly that. Offered as a list rather than resolved to the
     * one, because the screen asking has to be able to say "there is none
     * configured" or "there are two" instead of silently drawing the wrong day —
     * the same reason {@code OperationRepository} returns a list here.
     *
     * <p>Read-only and transactional: the product is a lazy association and this
     * reports its name.
     */
    @Transactional(readOnly = true)
    public List<AbsenceOperationDto> getActiveOperationsByCategoryNo(String categoryNo) {
        return operationRepository.findActiveByWorkCodeCategoryNo(categoryNo)
                .stream()
                .map(operation -> new AbsenceOperationDto(
                        operation.getId(),
                        operationMapper.effectiveOpName(operation),
                        // Standalone since V65 — the absence operations carry no
                        // product any more, and the caller no longer needs one.
                        operation.getProduct() == null ? null : operation.getProduct().getId(),
                        operation.getProduct() == null ? null
                                : displayNameService.productName(
                                        operation.getProduct().getId(),
                                        operation.getProduct().getProductName()),
                        operation.getWorkCodeCategory().getId(),
                        operation.getWorkCodeCategory().getCategoryNo()))
                .toList();
    }

    /**
     * The standalone (osnovne) operations a karton row may pick from — the
     * rows belonging to no product: bolovanje, godišnji odmor, neplaćeno
     * odsustvo, neradni dan and whatever an administrator adds. Same dating
     * rule as the per-product options: live, or archived after the karton's
     * date so an old shift still shows what was picked back then.
     */
    public List<OperationBasicInfoDto> getStandaloneOperations(LocalDate date) {
        return operationRepository
                .findStandaloneActiveOrArchivedAfterDate(date.atStartOfDay().atOffset(ZoneOffset.UTC))
                .stream()
                .map(operationMapper::toBasicDto)
                .toList();
    }

    public Page<OperationWithProductInfoRow> searchAll(SearchRequest request){
        Specification<Operation> spec = OperationSpecifications.fromSearchRequest(request);
        Pageable pageable = PageableBuilder.from(request);
        Page<OperationWithProductInfoRow> page =
                operationRepository.searchWithProjection(spec, pageable, OperationWithProductInfoRow.class);
        // The projection writes standard names; the viewer sees their role's
        // own. The product name stays BARE here — the grid renders the subtype
        // beside it as the emphasized kod, so composing it in would double it.
        page.forEach(row -> {
            row.setStandardName(row.getOperationName());
            row.setOperationName(displayNameService.operationName(row.getOperationId(), row.getOperationName()));
            row.setProductName(displayNameService.productName(row.getProductId(), row.getProductName()));
        });
        return page;
    }

    /** The standard shown name: productName [+ " " + subtype]; null stays null. */
    private static String composeProductName(String productName, String subtype) {
        if (productName == null) {
            return null;
        }
        return (subtype == null || subtype.isBlank()) ? productName : productName + " " + subtype;
    }

    /** The operations board's KPI figures — one request for the whole page. */
    @Transactional(readOnly = true)
    public OperationStatsRow getStats() {
        return operationRepository.getStats();
    }

    @Transactional(readOnly = true)
    public OperationWithProductNameDto getOperation(Long id){
        /*Operation operation = operationRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Operacija nije pronađena."));
        return operationMapper.toDto(operation);*/
        OperationWithProductNameDto dto = operationRepository.findByIdWithProduct(id)
                .orElseThrow(()->new IllegalArgumentException("Operacija nije pronađena."));

        // The projection carries standard names; the viewer sees their role's
        // own. The rename title prefills from standardName, never operationName.
        dto.setStandardName(dto.getOperationName());
        dto.setOperationName(displayNameService.operationName(dto.getId(), dto.getOperationName()));
        if (dto.getProductId() != null) {
            // The override renames the product, the subtype always rides along:
            // (role's name, else productName) + subtype.
            String shown = composeProductName(
                    displayNameService.productName(dto.getProductId(), dto.getProductName()),
                    dto.getProductSubtype());
            dto.setProductName(shown);
            dto.setProductDisplayName(shown);
        }

        /*
         * The V77 binding, read from the entity rather than joined into the
         * projection above: the table takes one row per attribute, so a join
         * could return this operation more than once and break the Optional.
         */
        operationRepository.findById(id).ifPresent(operation -> {
            List<OperationBindingDto> bindings = OperationMapper.bindingDtos(operation);
            dto.setBindings(bindings);
            if (!bindings.isEmpty()) {
                dto.setBindingAttributeName(bindings.get(0).attributeName());
                dto.setBindingOptionValue(bindings.get(0).optionValue());
            }
        });

        return dto;
    }

    @Transactional
    public OperationWithProductInfoRow updateOperation(Long id, OperationUpdateRequest request){

        Operation operation = operationRepository.findById(id)
                .orElseThrow(()-> new IllegalArgumentException("Operacija nije pronađena."));

        renameByHand(operation, request.getOperationName());
        if (operation.isStandalone()) {
            // A standalone operation keeps its invariants through every edit:
            // no norm of any kind, and never without a category.
            requireNoNormFields(request.getMinNorm(), request.getMaxNorm(),
                    request.getUnitsPerProduct(), request.getNormDate(), request.getTemporary());
            if (request.getWorkCodeCategoryId() == null) {
                throw new IllegalArgumentException("Osnovna operacija mora imati kategoriju rada");
            }
            operation.setNormRequired(false);
        } else {
            boolean normRequired = request.getNormRequired() == null || request.getNormRequired();
            operation.setNormRequired(normRequired);
            operation.setMinNorm(request.getMinNorm());
            operation.setMaxNorm(request.getMaxNorm());
            validateNormRules(operation);
            operation.setUnitsPerProduct(request.getUnitsPerProduct());
            applyNormDating(operation, request.getMinNorm(), request.getMaxNorm(),
                    request.getTemporary(), request.getNormDate());
        }
        operation.setWorkCodeCategory(resolveWorkCodeCategory(request.getWorkCodeCategoryId()));

        // V77: the step moves only when the form says one; group members keep
        // the same step AND the same units by invariant, so a member's change
        // moves them all — the alternative is a group whose union means nothing.
        if (request.getSortOrder() != null && !request.getSortOrder().equals(operation.getSortOrder())) {
            if (operation.getOperationGroup() != null) {
                for (Operation member : operationRepository.findByOperationGroup_Id(
                        operation.getOperationGroup().getId())) {
                    member.setSortOrder(request.getSortOrder());
                    operationRepository.save(member);
                }
            } else {
                operation.setSortOrder(request.getSortOrder());
            }
        }
        if (operation.getOperationGroup() != null) {
            for (Operation member : operationRepository.findByOperationGroup_Id(
                    operation.getOperationGroup().getId())) {
                if (!member.getId().equals(operation.getId())
                        && !java.util.Objects.equals(member.getUnitsPerProduct(), operation.getUnitsPerProduct())) {
                    member.setUnitsPerProduct(operation.getUnitsPerProduct());
                    operationRepository.save(member);
                }
            }
        }

        // The norm history follows the columns this form just wrote. Without it
        // the operation would work to one number while the history still marked
        // another as the one in force.
        normInForce.recordCurrentFromOperation(operation, normInForce.currentUser());

        return toRow(operation);
    }

    /** The grid row for one operation, product or not. */
    private OperationWithProductInfoRow toRow(Operation operation) {
        Product product = operation.getProduct();
        long count = product == null
                ? 0L
                : operationRepository.countByProduct_IdAndArchivedAtIsNull(product.getId());
        OperationWithProductInfoRow row = new OperationWithProductInfoRow(
                operation.getId(),
                product == null ? null : product.getId(),
                operationMapper.effectiveOpName(operation),
                product == null ? null
                        : displayNameService.productName(product.getId(), product.getProductName()),
                product == null ? null : product.getSubtype(),
                operation.getMinNorm(),
                operation.getMaxNorm(),
                operation.getUnitsPerProduct(),
                operation.getNormDate(),
                operation.getWorkCodeCategory() != null ? operation.getWorkCodeCategory().getId() : null,
                count,
                product == null ? null : product.getCatalogNumber(),
                operation.isTemporary(),
                operation.isStandalone(),
                operation.getDescription()
        );
        row.setStandardName(operation.getOpName());
        return row;
    }

    /**
     * A standalone operation has no norm, so a form sending any norm field for
     * one is not a smaller norm — it is a mistake, and it is said out loud.
     */
    private static void requireNoNormFields(Integer minNorm, Integer maxNorm,
                                            Integer unitsPerProduct, LocalDate normDate, Boolean temporary) {
        if (minNorm != null || maxNorm != null || unitsPerProduct != null
                || normDate != null || Boolean.TRUE.equals(temporary)) {
            throw new IllegalArgumentException("Osnovna operacija nema normu — polja norme moraju ostati prazna");
        }
    }

    /**
     * Archives an operation — but only once nothing still owes work on it.
     *
     * <p>Three things happen here that did not before, and each is deliberate:
     * <ul>
     *   <li>the caller must say WHY, and the reason is stored with the actor;
     *   <li>a live order that still owes pieces of this operation refuses the
     *       archive, with the orders named (see
     *       {@link OperationDetailService#getArchiveBlockers});
     *   <li>{@code archived_at} is stamped. Archiving used to clear the active
     *       flag only, which every list on the screen ignores — the operation
     *       stayed exactly where it was. An archive nobody can see is not one.
     * </ul>
     */
    @Transactional
    public void archiveOperation(Long id, String password, String reason, Authentication authentication) {

        User user = userRepository.findByUsername(authentication.getName())
                .orElseThrow();

        if (!passwordEncoder.matches(password, user.getPasswordHash())) {
            throw new WrongPasswordException("Wrong password");
        }

        archiveVerified(id, reason, user);
    }

    /**
     * The archive itself, once the actor is known to be who they say they are.
     *
     * <p>Split out for the selection bar: archiving twenty ticked operations is
     * ONE decision and one password, so the hash is matched once by the caller
     * and each operation is then archived on its own — with every rule a single
     * archive obeys, including the refusal while a live nalog still owes pieces
     * of that one operation.
     */
    @Transactional
    public void archiveVerified(Long id, String reason, User user) {
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("Razlog arhiviranja je obavezan");
        }

        Operation operation = operationRepository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Operacija nije pronađena."));

        if (operation.getArchivedAt() != null) {
            throw new IllegalStateException("Operacija je već arhivirana.");
        }

        List<String> blockers = operationDetailService.getArchiveBlockers(id);
        if (!blockers.isEmpty()) {
            throw new IllegalStateException(
                    "Operacija se ne može arhivirati dok postoje otvoreni zahtevi ili nezavršeni nalozi: "
                            + String.join("; ", blockers));
        }

        operation.setActive(false);
        operation.setArchivedAt(OffsetDateTime.now());
        operation.setArchivedReason(reason.trim());
        operation.setArchivedBy(user);

        // The decision, written beside the change (V79): the row above holds
        // only the LAST archive, this survives a restore.
        archiveEventService.record(ArchiveEntityType.OPERATION, id,
                ArchiveEvent.Action.ARCHIVE, reason);
    }

    /**
     * Brings a manually archived operation back (V80).
     *
     * <p>The DB used to forbid this outright ("kreirajte novu verziju
     * operacije") — a rule older than norm versioning, kept while duplicating
     * the row was the only way to freeze an old norm. The one rule with a
     * reason left is enforced here: an operation does not come back onto an
     * archived product. Its PRODUCT's restore is the way back for the whole
     * family, and brings the archived-by-product operations with it.
     *
     * <p>The norm history is not touched by design: the page immediately shows
     * which norm is in force and since when, and the return itself is a
     * recorded decision (V79) — which is what used to justify the ban.
     */
    @Transactional
    public void restoreOperation(Long id) {
        Operation operation = operationRepository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Operacija nije pronađena."));
        if (!operation.isArchived()) {
            return;
        }
        if (operation.getProduct() != null && operation.getProduct().isArchived()) {
            throw new ConflictException(
                    "Proizvod je arhiviran — prvo vratite proizvod; operacije arhivirane uz njega vraćaju se zajedno s njim.");
        }

        operation.reactivate();
        operation.setArchivedByProduct(false);
        // The columns hold only the CURRENT archive; the history lives in V79.
        operation.setArchivedReason(null);
        operation.setArchivedBy(null);

        archiveEventService.record(ArchiveEntityType.OPERATION, id,
                ArchiveEvent.Action.RESTORE, null);
    }

    /** Renames an operation and nothing else — the norm is not touched. */
    @Transactional
    public void renameOperation(Long id, String operationName) {
        String name = operationName == null ? "" : operationName.trim();
        if (name.isBlank()) {
            throw new IllegalArgumentException("Naziv operacije je obavezan");
        }

        Operation operation = operationRepository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Operacija nije pronađena."));

        renameByHand(operation, name);
    }

    /**
     * V92 — a name typed by a person. When it differs from the current one the
     * template is dropped: a hand-written name is never rebuilt over.
     */
    private void renameByHand(Operation operation, String name) {
        if (!java.util.Objects.equals(operation.getOpName(), name)) {
            // Checked BEFORE the entity changes: the check's query auto-flushes,
            // and a flushed clash would surface as the index error instead.
            requireUniqueNameForValues(operation.getProduct(), name,
                    operation.getBindingSignature(), operation.getId());
            operation.setOpNameTemplate(null);
        }
        operation.setOpName(name);
    }

    /**
     * V93 — the same name may repeat on a product for ANOTHER set of attribute
     * values ("Livenje" for Z duga and for Z), never for the same one. Checked
     * here so the refusal says what clashes; the unique index is the backstop.
     */
    private void requireUniqueNameForValues(Product product, String name, String signature, Long operationId) {
        if (product == null || name == null) {
            return;
        }
        String sig = signature == null ? "" : signature;
        if (operationRepository.existsSameNameAndValues(
                product.getId(), name.trim(), sig, operationId == null ? -1L : operationId)) {
            String values = sig.isEmpty()
                    ? "bez vrednosti atributa (za sve varijante)"
                    : "za iste vrednosti atributa";
            throw new com.aleksandarparipovic.marel_app.common.ConflictException(
                    "Na proizvodu već postoji operacija „" + name.trim() + "“ " + values
                            + ". Promenite naziv ili vrednosti atributa.");
        }
    }

    /**
     * Changes the work code category and nothing else — the norm is not touched.
     * The old value stays readable: the operations_history trigger records the
     * change, and the page's "Istorija izmena" reads it back.
     */
    @Transactional
    public void changeWorkCodeCategory(Long id, Long workCodeCategoryId) {
        Operation operation = operationRepository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Operacija nije pronađena."));

        // The same invariant every other edit path keeps.
        if (operation.isStandalone() && workCodeCategoryId == null) {
            throw new IllegalArgumentException("Osnovna operacija mora imati kategoriju rada");
        }
        operation.setWorkCodeCategory(resolveWorkCodeCategory(workCodeCategoryId));
    }

    /**
     * Changes units-per-product on its own, without opening the norm dialog.
     *
     * <p>The value still lives alongside the norm in the version history —
     * {@link OperationNormInForceService} keeps the operation's columns and the
     * version in force in agreement, and payroll reads the columns — so the
     * change is recorded there too, exactly as the edit form's path does it.
     */
    /**
     * V77 — the whole execution order of one product's operations, as one
     * transaction (the "Redosled izrade" drawer's save). The rules are the
     * single-step PATCH's, held across the batch:
     * <ul>
     *   <li>every named operation belongs to the product and is not standalone;
     *   <li>steps are 1-based; null unplaces;
     *   <li>group members share the step: naming ONE member moves the whole
     *       group, and naming two members of a group with DIFFERENT steps is a
     *       contradiction the request is refused for;
     *   <li>operations the request does not name keep the step they had.
     * </ul>
     */
    @Transactional
    public void reorderSteps(com.aleksandarparipovic.marel_app.operation.dto.OperationStepsRequest request) {
        Map<Long, Integer> wanted = new java.util.LinkedHashMap<>();
        for (var step : request.steps()) {
            if (step.sortOrder() != null && step.sortOrder() < 1) {
                throw new IllegalArgumentException("Korak mora biti najmanje 1.");
            }
            if (wanted.put(step.operationId(), step.sortOrder()) != null) {
                throw new IllegalArgumentException(
                        "Operacija " + step.operationId() + " je navedena dvaput.");
            }
        }

        List<Operation> named = operationRepository.findAllById(wanted.keySet());
        if (named.size() != wanted.size()) {
            throw new EntityNotFoundException("Neka od navedenih operacija ne postoji.");
        }

        // What each GROUP is asked to be — one answer per group, or a refusal.
        Map<Long, Integer> groupWanted = new java.util.LinkedHashMap<>();
        for (Operation operation : named) {
            if (operation.getProduct() == null || !operation.getProduct().getId().equals(request.productId())) {
                throw new ConflictException(
                        "Operacija „" + operation.getOpName() + "“ ne pripada ovom proizvodu.");
            }
            Integer step = wanted.get(operation.getId());
            if (operation.getOperationGroup() == null) {
                operation.setSortOrder(step);
                operationRepository.save(operation);
                continue;
            }
            Long groupId = operation.getOperationGroup().getId();
            if (groupWanted.containsKey(groupId)
                    && !Objects.equals(groupWanted.get(groupId), step)) {
                throw new ConflictException("Članovi grupe „"
                        + operation.getOperationGroup().getName()
                        + "“ moraju biti isti korak — zahtev im daje dva različita.");
            }
            groupWanted.put(groupId, step);
        }
        for (var entry : groupWanted.entrySet()) {
            for (Operation member : operationRepository.findByOperationGroup_Id(entry.getKey())) {
                member.setSortOrder(entry.getValue());
                operationRepository.save(member);
            }
        }
    }

    /**
     * V77 — the step ("korak") alone. Equal steps run in parallel, null is
     * unplaced. Group members share the step by invariant, so a member's change
     * moves the whole group — otherwise the group's union would straddle two
     * steps and mean nothing.
     */
    @Transactional
    public void changeSortOrder(Long id, Integer sortOrder) {
        Operation operation = operationRepository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Operacija nije pronađena."));
        if (operation.isStandalone()) {
            throw new IllegalArgumentException("Osnovna operacija ne pripada proizvodu, pa nema korak.");
        }
        if (sortOrder != null && sortOrder < 1) {
            throw new IllegalArgumentException("Korak mora biti najmanje 1.");
        }
        if (Objects.equals(operation.getSortOrder(), sortOrder)) {
            return;
        }
        if (operation.getOperationGroup() != null) {
            for (Operation member : operationRepository.findByOperationGroup_Id(
                    operation.getOperationGroup().getId())) {
                member.setSortOrder(sortOrder);
                operationRepository.save(member);
            }
        } else {
            operation.setSortOrder(sortOrder);
            operationRepository.save(operation);
        }
    }

    @Transactional
    public void changeUnitsPerProduct(Long id, Integer unitsPerProduct) {
        Operation operation = operationRepository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Operacija nije pronađena."));

        if (operation.isStandalone()) {
            throw new IllegalArgumentException(
                    "Osnovna operacija nema normu — polja norme moraju ostati prazna");
        }
        if (unitsPerProduct != null && unitsPerProduct < 1) {
            throw new IllegalArgumentException("Količina u sklopu mora biti najmanje 1");
        }

        operation.setUnitsPerProduct(unitsPerProduct);
        normInForce.recordCurrentFromOperation(operation, normInForce.currentUser());

        // V77: group members share units_per_product by invariant — a member's
        // change carries to the rest, each recording its own norm snapshot.
        if (operation.getOperationGroup() != null) {
            for (Operation member : operationRepository.findByOperationGroup_Id(
                    operation.getOperationGroup().getId())) {
                if (!member.getId().equals(operation.getId())
                        && !java.util.Objects.equals(member.getUnitsPerProduct(), unitsPerProduct)) {
                    member.setUnitsPerProduct(unitsPerProduct);
                    operationRepository.save(member);
                    normInForce.recordCurrentFromOperation(member, normInForce.currentUser());
                }
            }
        }
    }

    @Transactional
    public OperationWithProductInfoRow create(OperationCreateRequest request){
        Operation operation = new Operation();

        if (Boolean.TRUE.equals(request.getStandalone())) {
            // An OSNOVNA operation: no product, no norm, never without a
            // category — the DB checks repeat all three.
            if (request.getProductId() != null) {
                throw new IllegalArgumentException("Osnovna operacija ne pripada proizvodu");
            }
            if (request.getWorkCodeCategoryId() == null) {
                throw new IllegalArgumentException("Osnovna operacija mora imati kategoriju rada");
            }
            requireNoNormFields(request.getMinNorm(), request.getMaxNorm(),
                    request.getUnitsPerProduct(), request.getNormDate(), request.getTemporary());
            operation.setStandalone(true);
            operation.setNormRequired(false);
        } else {
            if (request.getProductId() == null) {
                throw new IllegalArgumentException("Operacija mora pripadati proizvodu");
            }
            Product product = productRepository.findById(request.getProductId())
                    .orElseThrow(()-> new EntityNotFoundException("Proizvod nije pronađen."));
            operation.setProduct(product);
            boolean normRequired = request.getNormRequired() == null || request.getNormRequired();
            operation.setNormRequired(normRequired);
            operation.setMinNorm(request.getMinNorm());
            operation.setMaxNorm(request.getMaxNorm());
            validateNormRules(operation);
            operation.setUnitsPerProduct(request.getUnitsPerProduct());
            applyNormDating(operation, request.getMinNorm(), request.getMaxNorm(),
                    request.getTemporary(), request.getNormDate());
        }

        operation.setOpName(request.getOperationName());
        operation.setDescription(request.getDescription());
        operation.setWorkCodeCategory(resolveWorkCodeCategory(request.getWorkCodeCategoryId()));
        operation.setSortOrder(request.getSortOrder());

        // V77: the binding travels with creation so the AddOperationsDrawer can
        // say "važi za Prohrom" in one request. Group membership is NOT set
        // here — a group has its own invariants and its own endpoints.
        List<Long> bindingOptionIds = request.resolvedBindingOptionIds();
        if (!bindingOptionIds.isEmpty()) {
            if (operation.getProduct() == null) {
                throw new IllegalArgumentException("Osnovna operacija nema varijante, pa ni binding.");
            }
            applyBinding(operation, bindingOptionIds);
        }
        // V93 — the operation is not managed yet, so nothing of it flushes here.
        requireUniqueNameForValues(operation.getProduct(), operation.getOpName(),
                operation.getBindingSignature(), null);
        // V92 — the template is kept only when it really produced this name.
        String template = request.getOperationNameTemplate();
        if (operation.getProduct() != null && OperationNameTemplate.hasPlaceholders(template)) {
            String rendered = OperationNameTemplate.render(template.trim(), OperationNameTemplate.labelsOf(operation));
            if (rendered != null && rendered.equals(OperationNameTemplate.normalize(operation.getOpName()))) {
                operation.setOpNameTemplate(template.trim());
            }
        }
        operation = operationRepository.save(operation);

        // An operation created WITH a norm starts its history there, rather than
        // carrying a norm the version table never saw.
        normInForce.recordCurrentFromOperation(operation, normInForce.currentUser());

        return toRow(operation);
    }

    /**
     * Sets or clears the binding: the attribute values this operation exists
     * for — at most one value per attribute, combined with AND (a variant must
     * carry every listed value). An empty list clears the binding.
     *
     * <p>On a group member the change is applied to EVERY member: the members
     * share the binding set by invariant, and changing them together is the
     * only edit that keeps it true.
     */
    @Transactional
    public void setBinding(Long operationId, List<Long> variantAttributeOptionIds) {
        Operation operation = operationRepository.findById(operationId)
                .orElseThrow(() -> new EntityNotFoundException("Operacija nije pronađena: " + operationId));
        if (operation.getProduct() == null) {
            throw new IllegalArgumentException("Osnovna operacija nema varijante, pa ni binding.");
        }
        List<Operation> targets = operation.getOperationGroup() == null
                ? List.of(operation)
                : operationRepository.findByOperationGroup_Id(operation.getOperationGroup().getId());
        // V93 — checked before anything changes (the query auto-flushes).
        String newSignature = Operation.signatureOf(
                variantAttributeOptionIds == null ? List.of() : variantAttributeOptionIds);
        for (Operation target : targets) {
            if (!newSignature.equals(target.getBindingSignature())) {
                requireUniqueNameForValues(target.getProduct(), target.getOpName(), newSignature, target.getId());
            }
        }
        for (Operation target : targets) {
            if (variantAttributeOptionIds == null || variantAttributeOptionIds.isEmpty()) {
                target.getVariantBindings().clear();
                target.refreshBindingSignature();
                operationValueCodes.invalidate();
            } else {
                applyBinding(target, variantAttributeOptionIds);
            }
            operationRepository.save(target);
        }
        // V92 — a template-named operation follows its new values.
        operationNameSync.afterBindingChanged(targets);
    }

    /**
     * Postavlja okidače USLOVNE operacije (V89): cela lista odjednom, kao
     * binding. Prazna lista vraća operaciju u običnu. Flag {@code is_conditional}
     * se vodi ODAVDE — on je ⇔ „lista nije prazna", nigde se ne pali ručno.
     *
     * <p>Invarijante (predlog 2026-12-07, odeljak 4): okidač i uslovna dele
     * proizvod (i baza to drži), okidač nije sâm uslovan i uslovna nije nikome
     * okidač (bez lanaca). Okidač SME biti član grupe — to je cela poenta
     * (Štancovanje obično).
     *
     * <p>Vlasnik 2026-12-10 — USLOVNA GRUPA: član grupe sme biti uslovan, a
     * uslov tada važi za ceo posao — lista okidača se upisuje SVIM članovima
     * odjednom (kao korak), pa grupa nikad nema članove sa različitim uslovima.
     * Okidač ne sme biti član iste grupe.
     */
    @Transactional
    public void setDependencies(Long operationId, List<Long> triggerOperationIds) {
        setDependencies(operationId, triggerOperationIds, List.of());
    }

    /**
     * @param triggerGroupIds V100 — okidači koji su CELE grupe („uz Štancovanje,
     *                        na bilo kojoj mašini"). Član takve grupe naveden i
     *                        pojedinačno se ne upisuje: grupa ga već pokriva.
     */
    @Transactional
    public void setDependencies(Long operationId, List<Long> triggerOperationIds, List<Long> triggerGroupIds) {
        Operation operation = operationRepository.findById(operationId)
                .orElseThrow(() -> new EntityNotFoundException("Operacija nije pronađena: " + operationId));
        if (operation.getProduct() == null) {
            throw new IllegalArgumentException("Osnovna operacija ne može biti uslovna.");
        }

        List<Long> triggerIds = distinctIds(triggerOperationIds);
        List<Long> groupIds = distinctIds(triggerGroupIds);

        OperationGroup ownGroup = operation.getOperationGroup();
        List<Operation> targets = ownGroup == null
                ? List.of(operation)
                : operationRepository.findByOperationGroup_Id(ownGroup.getId());
        Set<Long> targetIds = targets.stream().map(Operation::getId).collect(Collectors.toSet());

        if (!triggerIds.isEmpty() || !groupIds.isEmpty()) {
            for (Operation target : targets) {
                if (operationDependencyRepository.existsByOperation_Id(target.getId())) {
                    throw new IllegalArgumentException(target == operation
                            ? "Operacija je već okidač drugoj uslovnoj operaciji — lanci zavisnosti nisu dozvoljeni."
                            : "„" + operationMapper.effectiveOpName(target) + "“ iz iste grupe je okidač drugoj "
                                    + "uslovnoj operaciji — lanci zavisnosti nisu dozvoljeni.");
                }
            }
            if (ownGroup != null && operationDependencyRepository.existsByOperationGroup_Id(ownGroup.getId())) {
                throw new IllegalArgumentException("Grupa „" + ownGroup.getName()
                        + "“ je okidač drugoj uslovnoj operaciji — lanci zavisnosti nisu dozvoljeni.");
            }
        }

        Map<String, OperationDependency> wanted = new java.util.LinkedHashMap<>();
        Set<Long> coveredByGroup = new HashSet<>();
        for (Long groupId : groupIds) {
            OperationGroup group = requireTriggerGroup(groupId, operation);
            operationRepository.findByOperationGroup_Id(groupId)
                    .forEach(member -> coveredByGroup.add(member.getId()));
            OperationDependency row = OperationDependency.builder().operationGroup(group).build();
            wanted.put(row.triggerKey(), row);
        }
        for (Long triggerId : triggerIds) {
            if (coveredByGroup.contains(triggerId)) {
                continue;
            }
            if (triggerId.equals(operationId)) {
                throw new IllegalArgumentException("Operacija ne može zavisiti od same sebe.");
            }
            Operation trigger = operationRepository.findById(triggerId)
                    .orElseThrow(() -> new EntityNotFoundException("Operacija nije pronađena: " + triggerId));
            if (targetIds.contains(triggerId)) {
                throw new IllegalArgumentException(
                        "Okidač „" + trigger.getOpName() + "“ je u istoj grupi — grupa ne može zavisiti sama od sebe.");
            }
            if (trigger.getProduct() == null
                    || !trigger.getProduct().getId().equals(operation.getProduct().getId())) {
                throw new IllegalArgumentException(
                        "Okidač „" + trigger.getOpName() + "“ ne pripada istom proizvodu.");
            }
            if (trigger.isConditional()) {
                throw new IllegalArgumentException(
                        "Okidač „" + trigger.getOpName() + "“ je i sâm uslovna operacija — lanci zavisnosti nisu dozvoljeni.");
            }
            // Vlasnik 2026-12-08: okidač je AKTIVAN i važi za sve varijante ili
            // za TAČNO isti skup vrednosti kao uslovna — ime nije dovoljno
            // („Livenje Z" ide samo uz „Štancovanje Z" ili uz Štancovanje za sve).
            if (trigger.isArchived() || !trigger.isActive()) {
                throw new IllegalArgumentException(
                        "Okidač „" + trigger.getOpName() + "“ je arhiviran — uslov može da zavisi samo od aktivne operacije.");
            }
            if (!trigger.getBindingSignature().isEmpty()
                    && !trigger.getBindingSignature().equals(operation.getBindingSignature())) {
                throw new IllegalArgumentException(
                        "Okidač „" + trigger.getOpName() + "“ važi za druge vrednosti atributa — okidač sme biti "
                                + "samo operacija bez vrednosti atributa ili sa istim vrednostima kao uslovna operacija.");
            }
            OperationDependency row = OperationDependency.builder().operation(trigger).build();
            wanted.put(row.triggerKey(), row);
        }

        for (Operation target : targets) {
            // DELTA, ne clear+add: orphanRemoval briše POSLE insert-a, pa bi
            // isti par ponovo dodat udario u uq_od_pair / uq_od_group_pair.
            target.getDependsOn().removeIf(d -> !wanted.containsKey(d.triggerKey()));
            Set<String> present = target.getDependsOn().stream()
                    .map(OperationDependency::triggerKey)
                    .collect(Collectors.toSet());
            wanted.forEach((key, row) -> {
                if (!present.contains(key)) {
                    target.getDependsOn().add(OperationDependency.builder()
                            .operation(row.getOperation())
                            .operationGroup(row.getOperationGroup())
                            .requiredOperation(target)
                            .productId(target.getProduct().getId())
                            .build());
                }
            });
            target.setConditional(!wanted.isEmpty());
            operationRepository.save(target);
        }
    }

    /** V100 — pravila za okidač koji je cela grupa; ista kao za pojedinačnu operaciju. */
    private OperationGroup requireTriggerGroup(Long groupId, Operation conditional) {
        OperationGroup group = operationGroupRepository.findById(groupId)
                .orElseThrow(() -> new EntityNotFoundException("Grupa operacija nije pronađena: " + groupId));
        String name = "Grupa „" + group.getName() + "“";
        if (conditional.getOperationGroup() != null && conditional.getOperationGroup().getId().equals(groupId)) {
            throw new IllegalArgumentException(name + " ne može zavisiti sama od sebe.");
        }
        if (!group.getProduct().getId().equals(conditional.getProduct().getId())) {
            throw new IllegalArgumentException(name + " ne pripada istom proizvodu.");
        }
        List<Operation> members = operationRepository.findByOperationGroup_Id(groupId);
        List<Operation> live = members.stream().filter(m -> !m.isArchived() && m.isActive()).toList();
        if (group.isArchived() || live.isEmpty()) {
            throw new IllegalArgumentException(
                    name + " nema nijednu aktivnu mašinu — uslov može da zavisi samo od aktivne grupe.");
        }
        if (members.stream().anyMatch(Operation::isConditional)) {
            throw new IllegalArgumentException(
                    name + " je i sâma uslovna — lanci zavisnosti nisu dozvoljeni.");
        }
        // Članovi dele vrednosti atributa, pa prvi govori za sve.
        String values = live.getFirst().getBindingSignature();
        if (!values.isEmpty() && !values.equals(conditional.getBindingSignature())) {
            throw new IllegalArgumentException(
                    name + " važi za druge vrednosti atributa — okidač sme biti samo grupa bez vrednosti "
                            + "atributa ili sa istim vrednostima kao uslovna operacija.");
        }
        return group;
    }

    private static List<Long> distinctIds(List<Long> ids) {
        return ids == null ? List.of() : ids.stream().filter(Objects::nonNull).distinct().toList();
    }

    /**
     * Obe strane zavisnosti jedne operacije — sekcija „Zavisnosti" na stranici.
     * {@code requiredBy} obuhvata i one koji čekaju na celu njenu grupu; takav
     * red nosi i grupu (V100).
     */
    @Transactional(readOnly = true)
    public com.aleksandarparipovic.marel_app.operation.dto.OperationDependenciesDto getDependencies(Long operationId) {
        Operation operation = operationRepository.findById(operationId)
                .orElseThrow(() -> new EntityNotFoundException("Operacija nije pronađena: " + operationId));
        List<OperationDependency> waiting = new ArrayList<>(
                operationDependencyRepository.findByOperation_Id(operationId));
        if (operation.getOperationGroup() != null) {
            waiting.addAll(operationDependencyRepository.findByOperationGroup_Id(
                    operation.getOperationGroup().getId()));
        }
        List<com.aleksandarparipovic.marel_app.operation.dto.OperationDependencyRefDto> requiredBy =
                waiting.stream()
                        .map(d -> new com.aleksandarparipovic.marel_app.operation.dto.OperationDependencyRefDto(
                                d.getRequiredOperation().getId(),
                                operationMapper.effectiveOpName(d.getRequiredOperation()),
                                d.getOperationGroup() == null ? null : d.getOperationGroup().getId(),
                                d.getOperationGroup() == null ? null : d.getOperationGroup().getName()))
                        .toList();
        return new com.aleksandarparipovic.marel_app.operation.dto.OperationDependenciesDto(
                operation.isConditional(), operationMapper.dependsOnRefs(operation), requiredBy);
    }

    /** Replaces the operation's binding with the given options, after the checks. */
    private void applyBinding(Operation operation, List<Long> optionIds) {
        Product product = operation.getProduct();
        // One value per attribute (uq_ovo_operation_attr) — checked here so the
        // refusal names the attribute instead of surfacing a constraint error.
        Map<Long, VariantAttributeOption> byAttribute = new java.util.LinkedHashMap<>();
        for (Long optionId : optionIds) {
            if (optionId == null) {
                continue;
            }
            VariantAttributeOption option = variantAttributeOptionRepository.findById(optionId)
                    .orElseThrow(() -> new EntityNotFoundException("Opcija varijantnog atributa nije pronađena: " + optionId));
            if (product.getProductType() == null
                    || !option.getAttribute().getProductType().getId().equals(product.getProductType().getId())) {
                throw new IllegalArgumentException("Opcija ne pripada tipu ovog proizvoda.");
            }
            if (option.isArchived() || option.getAttribute().isArchived()) {
                throw new IllegalArgumentException(
                        "Opcija „" + option.getValue() + "“ je arhivirana i ne ulazi u nove bindinge.");
            }
            VariantAttributeOption previous = byAttribute.put(option.getAttribute().getId(), option);
            if (previous != null && !previous.getId().equals(option.getId())) {
                throw new IllegalArgumentException(
                        "Atribut „" + option.getAttribute().getName()
                                + "“ može nositi najviše jednu vrednost u bindingu.");
            }
        }
        // Written as a DELTA, not clear-then-add: Hibernate flushes INSERTs before
        // orphan DELETEs, so re-adding a row for an attribute already bound would
        // hit uq_ovo_operation_attr. A changed value updates the existing row.
        Map<Long, OperationVariantOption> existing = new java.util.HashMap<>();
        for (OperationVariantOption binding : operation.getVariantBindings()) {
            existing.put(binding.getAttribute().getId(), binding);
        }
        operation.getVariantBindings().removeIf(b -> !byAttribute.containsKey(b.getAttribute().getId()));
        for (VariantAttributeOption option : byAttribute.values()) {
            OperationVariantOption current = existing.get(option.getAttribute().getId());
            if (current != null) {
                current.setOption(option);
            } else {
                operation.getVariantBindings().add(OperationVariantOption.builder()
                        .operation(operation)
                        .attribute(option.getAttribute())
                        .option(option)
                        .build());
            }
        }
        operation.refreshBindingSignature();
        operationValueCodes.invalidate();
    }

    /**
     * Copies existing operations onto a product — the "dodaj iz kataloga" /
     * "preuzmi od proizvoda" flows on the product page. Each id names a LIVE
     * source operation; the copy takes the operation's definition (name,
     * category, norm, units, description) and starts its own norm history at
     * the copied values. What it deliberately does NOT take: the source's norm
     * version history, work logs, or archive state — the copy is a new
     * operation that happens to start where the source is today.
     *
     * <p>Duplicates are skipped, not refused: a name the target already
     * carries for the same set of values (compared case-insensitively, matching
     * {@code uq_operations_product_op_name_binding_ci}, archived rows too), an
     * id repeated in the batch,
     * or a source already belonging to the target. The result names both
     * halves so the modal can say what happened.
     */
    @Transactional
    public CopyOperationsResult copyOperationsToProduct(CopyOperationsRequest request) {
        Product target = productRepository.findByIdAndArchivedAtIsNull(request.getTargetProductId())
                .orElseThrow(() -> new EntityNotFoundException("Proizvod nije pronađen."));

        // V93 — "taken" is a name for a set of values, archived rows included.
        Set<String> takenNames = takenNameKeys(target.getId());

        List<String> copied = new java.util.ArrayList<>();
        List<String> skipped = new java.util.ArrayList<>();
        Set<Long> seenIds = new HashSet<>();

        for (Long operationId : request.getOperationIds()) {
            if (operationId == null || !seenIds.add(operationId)) {
                continue;
            }
            Operation source = operationRepository.findById(operationId)
                    .orElseThrow(() -> new EntityNotFoundException(
                            "Operacija nije pronađena: " + operationId));
            // A standalone source has no product to copy from — skipped, not
            // refused, like every other row the copy cannot take.
            if (source.isArchived() || source.getProduct() == null
                    || source.getProduct().getId().equals(target.getId())) {
                skipped.add(source.getOpName());
                continue;
            }
            Long sourceTypeId = source.getProduct().getProductType() == null
                    ? null : source.getProduct().getProductType().getId();
            Long targetTypeId = target.getProductType() == null
                    ? null : target.getProductType().getId();
            boolean sameType = sourceTypeId != null && sourceTypeId.equals(targetTypeId);
            if (!takenNames.add(nameKey(source.getOpName(), sameType ? source.getBindingSignature() : ""))) {
                skipped.add(source.getOpName());
                continue;
            }

            Operation copy = new Operation();
            copy.setProduct(target);
            copy.setOpName(source.getOpName());
            copy.setDescription(source.getDescription());
            copy.setWorkCodeCategory(source.getWorkCodeCategory());
            copy.setNormRequired(source.isNormRequired());
            copy.setMinNorm(source.getMinNorm());
            copy.setMaxNorm(source.getMaxNorm());
            copy.setUnitsPerProduct(source.getUnitsPerProduct());
            copy.setNormDate(source.getNormDate());
            copy.setTemporary(source.isTemporary());

            /*
             * V77 — the binding travels only where it keeps meaning something:
             * onto a product of the SAME type (the option is the type's). A
             * different type drops it. Group membership is never copied — the
             * group is the source product's own set of machines.
             */
            if (sameType) {
                for (OperationVariantOption binding : source.getVariantBindings()) {
                    copy.getVariantBindings().add(OperationVariantOption.builder()
                            .operation(copy)
                            .attribute(binding.getAttribute())
                            .option(binding.getOption())
                            .build());
                }
                // V92 — the template means something only next to the binding.
                copy.setOpNameTemplate(source.getOpNameTemplate());
                copy.refreshBindingSignature();
                operationValueCodes.invalidate();
            }
            copy = operationRepository.save(copy);

            // The copy starts its norm history where the source is today —
            // same reason create() records one: a norm the version table never
            // saw is a norm the audit trail cannot explain.
            normInForce.recordCurrentFromOperation(copy, normInForce.currentUser());
            copied.add(copy.getOpName());
        }

        return new CopyOperationsResult(copied, skipped);
    }

    /**
     * Copies a product type's TEMPLATE operations onto a product — the "preuzmi
     * operacije tipa" flow when a product is created or edited. Each id names a
     * template operation ({@code product_type_operations}); the copy takes its
     * definition (name, category, suggested norm, units, description) and starts
     * its own norm history there.
     *
     * <p>The template carries no norm DATE, so the copy is left undated: when it
     * has a suggested norm it is recorded as a provisional ("privremena") norm —
     * a norm without a date, by the operation's own definition — for the product's
     * real dated norm to replace later. What it deliberately does NOT bring: any
     * link back to the template. Once copied, the operation is fully independent;
     * editing or retiring the template never touches it (a snapshot).
     *
     * <p>Duplicates are skipped, not refused, exactly like
     * {@link #copyOperationsToProduct}: a name the target already carries live
     * (case-insensitively), an id repeated in the batch, or a retired template.
     */
    @Transactional
    public CopyOperationsResult copyTypeOperationsToProduct(CopyTypeOperationsRequest request) {
        Product target = productRepository.findByIdAndArchivedAtIsNull(request.getTargetProductId())
                .orElseThrow(() -> new EntityNotFoundException("Proizvod nije pronađen."));

        Set<String> takenNames = takenNameKeys(target.getId());

        List<String> copied = new java.util.ArrayList<>();
        List<String> skipped = new java.util.ArrayList<>();
        Set<Long> seenIds = new HashSet<>();

        for (Long templateId : request.getProductTypeOperationIds()) {
            if (templateId == null || !seenIds.add(templateId)) {
                continue;
            }
            var template = productTypeOperationRepository.findById(templateId)
                    .orElseThrow(() -> new EntityNotFoundException(
                            "Operacija tipa nije pronađena: " + templateId));
            if (Boolean.FALSE.equals(template.getIsActive())) {
                skipped.add(template.getOpName());
                continue;
            }
            // The copy carries no binding, so it is taken by the unbound name.
            if (!takenNames.add(nameKey(template.getOpName(), ""))) {
                skipped.add(template.getOpName());
                continue;
            }

            Operation copy = new Operation();
            copy.setProduct(target);
            copy.setOpName(template.getOpName());
            copy.setDescription(template.getDescription());
            copy.setWorkCodeCategory(template.getWorkCodeCategory());
            copy.setNormRequired(Boolean.TRUE.equals(template.getNormRequired()));
            copy.setMinNorm(template.getDefaultMinNorm());
            copy.setMaxNorm(template.getDefaultMaxNorm());
            copy.setUnitsPerProduct(template.getDefaultUnitsPerProduct());
            // The template has no date; a defaulted norm is therefore undated, which
            // is precisely what "privremena" means on an operation. The person
            // entering the product's real norm dates it then.
            copy.setNormDate(null);
            copy.setTemporary(hasNormValue(template.getDefaultMinNorm(), template.getDefaultMaxNorm()));
            copy = operationRepository.save(copy);

            normInForce.recordCurrentFromOperation(copy, normInForce.currentUser());
            copied.add(copy.getOpName());
        }

        return new CopyOperationsResult(copied, skipped);
    }

    /** V93 — every (name, values) pair the product already carries, archived rows too. */
    private Set<String> takenNameKeys(Long productId) {
        Set<String> keys = new HashSet<>();
        for (Object[] row : operationRepository.findIdNameAndSignatureByProductId(productId)) {
            keys.add(row[1] + "|" + row[2]);
        }
        return keys;
    }

    /** Must match the DB's lower(): Java ROOT lower-casing agrees for Latin text. */
    private static String nameKey(String name, String signature) {
        return name.toLowerCase(java.util.Locale.ROOT) + "|" + (signature == null ? "" : signature);
    }

    private static boolean hasNormValue(Integer minNorm, Integer maxNorm) {
        return minNorm != null || maxNorm != null;
    }

    /**
     * Settles the norm's dating on the operation from what the form sent.
     *
     * <p>The date is the date a NORM applies from, so an operation without a
     * norm value carries neither a date nor the temporary flag. When a norm IS
     * present the two are mutually exclusive: "privremena" means the norm was
     * entered without a date on purpose, so it clears the date; a norm with a
     * date is never temporary. This mirrors the norm-version form and keeps the
     * derived norm-version row inside its {@code NOT is_temporary OR norm_date
     * IS NULL} check.
     */
    private static void applyNormDating(Operation operation, Integer minNorm, Integer maxNorm,
                                        Boolean temporary, LocalDate normDate) {
        boolean hasNorm = hasNormValue(minNorm, maxNorm);
        boolean isTemporary = hasNorm && Boolean.TRUE.equals(temporary);
        operation.setTemporary(isTemporary);
        operation.setNormDate(hasNorm && !isTemporary ? normDate : null);
    }

    private void validateNormRules(Operation operation) {
        if (!operation.isNormRequired()) {
            return;
        }
        if (!operation.isNormValueValid()) {
            throw new IllegalArgumentException("Kada je norma obavezna, minimalna i maksimalna norma moraju biti veće od 0, a minimalna ne sme biti veća od maksimalne.");
        }
    }
}
