package com.aleksandarparipovic.marel_app.product_copy;

import com.aleksandarparipovic.marel_app.operation.Operation;
import com.aleksandarparipovic.marel_app.operation.OperationDependency;
import com.aleksandarparipovic.marel_app.operation.OperationGroup;
import com.aleksandarparipovic.marel_app.operation.OperationNameTemplate;
import com.aleksandarparipovic.marel_app.operation.OperationValueCodes;
import com.aleksandarparipovic.marel_app.operation.OperationVariantOption;
import com.aleksandarparipovic.marel_app.operation.repository.OperationGroupRepository;
import com.aleksandarparipovic.marel_app.operation.repository.OperationRepository;
import com.aleksandarparipovic.marel_app.operation_norm_version.OperationNormInForceService;
import com.aleksandarparipovic.marel_app.product.Product;
import com.aleksandarparipovic.marel_app.product.repository.ProductRepository;
import com.aleksandarparipovic.marel_app.product_copy.ProductCopyResult.Item;
import com.aleksandarparipovic.marel_app.product_copy.ProductCopyResult.Section;
import com.aleksandarparipovic.marel_app.product_custom_attribute.ProductCustomAttribute;
import com.aleksandarparipovic.marel_app.product_custom_attribute.ProductCustomAttributeRepository;
import com.aleksandarparipovic.marel_app.product_operation_template.ProductOperationTemplate;
import com.aleksandarparipovic.marel_app.product_operation_template.ProductOperationTemplateBindingAttribute;
import com.aleksandarparipovic.marel_app.product_operation_template.ProductOperationTemplateDependency;
import com.aleksandarparipovic.marel_app.product_operation_template.ProductOperationTemplateRepository;
import com.aleksandarparipovic.marel_app.product_variant.ProductVariantRepository;
import com.aleksandarparipovic.marel_app.variant_attribute.VariantAttribute;
import com.aleksandarparipovic.marel_app.variant_attribute.VariantAttributeOption;
import com.aleksandarparipovic.marel_app.variant_attribute.VariantAttributeOptionRepository;
import com.aleksandarparipovic.marel_app.variant_attribute.VariantAttributeRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionAspectSupport;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Taking over technical data, attributes and operations from another product —
 * what a type's shared schema and operation template used to be for.
 *
 * <p><b>Nothing already on the product is changed.</b> What it has under the same
 * name stays as it is and is reported as skipped, so the same copy twice adds
 * nothing the second time. Values are matched by name, and what a person archived
 * here is not brought back through the side door.
 *
 * <p><b>A copy, not a link.</b> A copied norm starts its own history where the
 * source is today. Catalogue number, code, photos, substitutes, variants and
 * orders belong to the one product and never travel.
 */
@Service
@RequiredArgsConstructor
public class ProductCopyService {

    private static final Comparator<Operation> STEP_ORDER = Comparator
            .comparing(Operation::getSortOrder, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(Operation::getId);

    private final ProductRepository products;
    private final ProductCustomAttributeRepository specLines;
    private final VariantAttributeRepository attributes;
    private final VariantAttributeOptionRepository options;
    private final ProductVariantRepository variants;
    private final OperationRepository operations;
    private final OperationGroupRepository groups;
    private final ProductOperationTemplateRepository templates;
    private final OperationNormInForceService normInForce;
    private final OperationValueCodes operationValueCodes;
    private final EntityManager entityManager;

    /** Runs the copy and takes it back, so what it promises is what {@link #copy} does. */
    @Transactional
    public ProductCopyResult preview(Long targetId, ProductCopyRequest request) {
        ProductCopyResult result = copy(targetId, request);
        TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
        return result;
    }

    @Transactional
    public ProductCopyResult copy(Long targetId, ProductCopyRequest request) {
        if (!request.isSpecLines() && !request.isVariantAttributes() && !request.isOperations()
                && !request.isOperationTemplates()) {
            throw new IllegalArgumentException("Izaberite šta se preuzima.");
        }
        if (targetId.equals(request.getSourceProductId())) {
            throw new IllegalArgumentException("Proizvod ne može da preuzima sam od sebe.");
        }
        Product target = requireLive(targetId);
        Product source = requireLive(request.getSourceProductId());

        Run run = new Run(target, request);
        if (request.isSpecLines()) {
            run.copySpecLines(source);
        }
        List<Operation> chosen = request.isOperations() ? chosenOperations(source, request.getOperationIds()) : List.of();
        List<ProductOperationTemplate> chosenTemplates = request.isOperationTemplates()
                ? templates.findByProduct_IdAndIsActiveTrueOrderBySortOrderAscOpNameAsc(source.getId()) : List.of();
        run.copyAttributes(source, chosen, chosenTemplates);
        if (!chosen.isEmpty()) {
            run.copyOperations(chosen);
            run.copyGroups(chosen);
            run.copyConditions(chosen);
        }
        run.copyTemplates(chosenTemplates);
        entityManager.flush();
        operationValueCodes.invalidate();
        return run.result();
    }

    private Product requireLive(Long id) {
        return products.findByIdAndArchivedAtIsNull(id)
                .orElseThrow(() -> new EntityNotFoundException("Proizvod nije pronađen."));
    }

    private List<Operation> chosenOperations(Product source, List<Long> ids) {
        List<Operation> live = operations.findByProductIdAndArchivedAtIsNull(source.getId()).stream()
                .sorted(STEP_ORDER)
                .toList();
        if (ids == null) {
            return live;
        }
        Set<Long> wanted = new HashSet<>(ids);
        List<Operation> chosen = live.stream().filter(operation -> wanted.contains(operation.getId())).toList();
        if (chosen.size() != wanted.size()) {
            throw new EntityNotFoundException("Neka od izabranih operacija više ne postoji. Osvežite stranicu.");
        }
        return chosen;
    }

    private static String key(String text) {
        return text == null ? "" : text.trim().toLowerCase(Locale.ROOT);
    }

    /** One copy: what became what, and what is to be said about it. */
    private final class Run {

        private final Product target;
        private final ProductCopyRequest request;

        private final Section lines = section();
        private final Section attributeRows = section();
        private final Section operationRows = section();
        private final Section groupRows = section();
        private final Section templateRows = section();
        private final List<String> notes = new ArrayList<>();

        /** Source attribute id → the target's live attribute. */
        private final Map<Long, VariantAttribute> attributeOf = new HashMap<>();
        /** Source option id → the target's option. */
        private final Map<Long, VariantAttributeOption> optionOf = new HashMap<>();
        /** Source operation id → its copy, or the one the target already had. */
        private final Map<Long, Operation> operationOf = new HashMap<>();
        private final Map<Long, Operation> copies = new LinkedHashMap<>();
        /** Source group id → the target's group its machines now stand in. */
        private final Map<Long, OperationGroup> groupOf = new HashMap<>();

        private Run(Product target, ProductCopyRequest request) {
            this.target = target;
            this.request = request;
        }

        private static Section section() {
            return new Section(new ArrayList<>(), new ArrayList<>());
        }

        private ProductCopyResult result() {
            return new ProductCopyResult(lines, attributeRows, operationRows, groupRows, templateRows, notes);
        }

        // ── technical data ──────────────────────────────────────────────────

        private void copySpecLines(Product source) {
            List<ProductCustomAttribute> present = specLines.findByProduct_IdOrderBySortOrderAscNameAsc(target.getId());
            Set<String> names = present.stream().map(line -> key(line.getName())).collect(Collectors.toSet());
            int order = present.stream().mapToInt(ProductCustomAttribute::getSortOrder).max().orElse(0);
            for (ProductCustomAttribute line : specLines.findByProduct_IdOrderBySortOrderAscNameAsc(source.getId())) {
                if (!names.add(key(line.getName()))) {
                    lines.skipped().add(new Item(line.getName(), "već postoji"));
                    continue;
                }
                String value = request.isSpecValues() ? line.getValue() : null;
                specLines.save(ProductCustomAttribute.builder()
                        .product(target)
                        .name(line.getName())
                        .unit(line.getUnit())
                        .value(value)
                        .sortOrder(++order)
                        .build());
                lines.added().add(new Item(line.getName(), value == null || line.getUnit() == null
                        ? value : value + " " + line.getUnit()));
            }
        }

        // ── attributes ──────────────────────────────────────────────────────

        /**
         * All of them when asked for, and always the values the chosen operations are bound to.
         * A template names an attribute without a value, so it brings all of its values.
         */
        private void copyAttributes(Product source, List<Operation> chosen, List<ProductOperationTemplate> chosenTemplates) {
            Set<Long> needed = chosen.stream()
                    .flatMap(operation -> operation.getVariantBindings().stream())
                    .map(binding -> binding.getOption().getId())
                    .collect(Collectors.toSet());
            Set<Long> whole = chosenTemplates.stream()
                    .flatMap(template -> template.getBindingAttributes().stream())
                    .map(binding -> binding.getAttribute().getId())
                    .collect(Collectors.toSet());
            if (!request.isVariantAttributes() && needed.isEmpty() && whole.isEmpty()) {
                return;
            }
            List<VariantAttribute> present = attributes.findByProduct_IdOrderBySortOrderAscNameAsc(target.getId());
            int order = present.stream().mapToInt(VariantAttribute::getSortOrder).max().orElse(0);
            boolean hasVariants = variants.existsByProduct_IdAndArchivedAtIsNull(target.getId());

            for (VariantAttribute from : attributes
                    .findByProduct_IdAndArchivedAtIsNullOrderBySortOrderAscNameAsc(source.getId())) {
                List<VariantAttributeOption> wanted = options
                        .findByAttribute_IdOrderBySortOrderAscValueAsc(from.getId()).stream()
                        .filter(option -> !option.isArchived())
                        .filter(option -> request.isVariantAttributes() || whole.contains(from.getId())
                                || needed.contains(option.getId()))
                        .toList();
                if (wanted.isEmpty() && !request.isVariantAttributes() && !whole.contains(from.getId())) {
                    continue;
                }
                // A live one first: an archived namesake may stand beside it.
                VariantAttribute to = present.stream()
                        .filter(attribute -> key(attribute.getName()).equals(key(from.getName())))
                        .min(Comparator.comparing(VariantAttribute::isArchived))
                        .orElse(null);
                if (to != null && to.isArchived()) {
                    attributeRows.skipped().add(new Item(from.getName(), "na ovom proizvodu je arhiviran"));
                    continue;
                }
                boolean fresh = to == null;
                if (fresh) {
                    to = attributes.save(VariantAttribute.builder()
                            .product(target)
                            .name(from.getName())
                            .required(from.getRequired())
                            .sortOrder(++order)
                            .build());
                    if (hasVariants && Boolean.TRUE.equals(from.getRequired())) {
                        notes.add("Atribut „%s“ je obavezan, a postojeće varijante ga nemaju. One ostaju važeće."
                                .formatted(from.getName()));
                    }
                }
                attributeOf.put(from.getId(), to);
                copyOptions(from, to, wanted, fresh);
            }
        }

        private void copyOptions(VariantAttribute from, VariantAttribute to,
                                 List<VariantAttributeOption> wanted, boolean fresh) {
            List<VariantAttributeOption> present = fresh ? List.of()
                    : options.findByAttribute_IdOrderBySortOrderAscValueAsc(to.getId());
            int order = present.stream().mapToInt(VariantAttributeOption::getSortOrder).max().orElse(0);
            List<String> added = new ArrayList<>();
            for (VariantAttributeOption option : wanted) {
                VariantAttributeOption mine = present.stream()
                        .filter(other -> key(other.getValue()).equals(key(option.getValue())))
                        .min(Comparator.comparing(VariantAttributeOption::isArchived))
                        .orElse(null);
                if (mine != null && mine.isArchived()) {
                    attributeRows.skipped().add(new Item(from.getName() + ": " + option.getValue(),
                            "na ovom proizvodu je arhivirana"));
                    continue;
                }
                if (mine == null) {
                    mine = options.save(VariantAttributeOption.builder()
                            .attribute(to)
                            .value(option.getValue())
                            .code(option.getCode())
                            .sortOrder(++order)
                            .build());
                    added.add(option.getValue());
                }
                optionOf.put(option.getId(), mine);
            }
            if (fresh || !added.isEmpty()) {
                attributeRows.added().add(new Item(from.getName(), added.isEmpty() ? null : String.join(", ", added)));
            } else if (request.isVariantAttributes()) {
                attributeRows.skipped().add(new Item(from.getName(), "već postoji sa svim vrednostima"));
            }
        }

        // ── operations ──────────────────────────────────────────────────────

        private void copyOperations(List<Operation> chosen) {
            // Archived ones too: the unique index does not let their name be taken either.
            Map<String, Operation> taken = new HashMap<>();
            boolean placed = false;
            for (Object[] row : operations.findIdNameAndSignatureByProductId(target.getId())) {
                Operation operation = operations.findById(((Number) row[0]).longValue()).orElseThrow();
                taken.put(row[1] + "|" + row[2], operation);
                placed |= !operation.isArchived() && operation.getSortOrder() != null;
            }

            for (Operation from : chosen) {
                OperationVariantOption lost = from.getVariantBindings().stream()
                        .filter(binding -> !optionOf.containsKey(binding.getOption().getId()))
                        .findFirst().orElse(null);
                if (lost != null) {
                    operationRows.skipped().add(new Item(from.getOpName(),
                            "vezana je za arhiviranu vrednost „" + lost.getOption().getValue() + "“"));
                    continue;
                }
                Operation copy = new Operation();
                copy.setProduct(target);
                for (OperationVariantOption binding : from.getVariantBindings()) {
                    VariantAttributeOption mine = optionOf.get(binding.getOption().getId());
                    copy.getVariantBindings().add(OperationVariantOption.builder()
                            .operation(copy).attribute(mine.getAttribute()).option(mine).build());
                }
                copy.refreshBindingSignature();
                // The same value may carry another code here, and the name shows the code.
                String rendered = OperationNameTemplate.render(from.getOpNameTemplate(), OperationNameTemplate.labelsOf(copy));
                copy.setOpName(rendered != null ? rendered : from.getOpName());
                copy.setOpNameTemplate(rendered != null ? from.getOpNameTemplate() : null);

                String nameKey = copy.getOpName().toLowerCase(Locale.ROOT) + "|" + copy.getBindingSignature();
                Operation present = taken.get(nameKey);
                if (present != null) {
                    operationRows.skipped().add(new Item(withValues(copy), present.isArchived()
                            ? "postoji u arhivi ovog proizvoda" : "već postoji"));
                    if (!present.isArchived()) {
                        operationOf.put(from.getId(), present);
                    }
                    continue;
                }

                copy.setDescription(from.getDescription());
                copy.setWorkCodeCategory(from.getWorkCodeCategory());
                copy.setUnitsPerProduct(from.getUnitsPerProduct());
                // Two routes cannot be merged by guessing: beside existing steps the copies wait to be placed.
                copy.setSortOrder(placed ? null : from.getSortOrder());
                copy.setNormRequired(request.isNorms() && from.isNormRequired());
                if (request.isNorms()) {
                    copy.setMinNorm(from.getMinNorm());
                    copy.setMaxNorm(from.getMaxNorm());
                    copy.setNormDate(from.getNormDate());
                    copy.setTemporary(from.isTemporary());
                }
                copy = operations.save(copy);
                normInForce.recordCurrentFromOperation(copy, normInForce.currentUser());

                taken.put(nameKey, copy);
                operationOf.put(from.getId(), copy);
                copies.put(from.getId(), copy);
                operationRows.added().add(new Item(withValues(copy), norm(copy)));
            }

            if (placed && chosen.stream().anyMatch(from -> copies.containsKey(from.getId()) && from.getSortOrder() != null)) {
                notes.add("Proizvod već ima redosled izrade, pa preuzete operacije nemaju korak. Rasporedite ih u „Redosled izrade“.");
            }
            if (!request.isNorms() && !copies.isEmpty()) {
                notes.add("Operacije se preuzimaju bez normi, i norma za njih nije obavezna dok se ne unese.");
            }
        }

        private static String withValues(Operation operation) {
            if (operation.getVariantBindings().isEmpty()) {
                return operation.getOpName();
            }
            return operation.getOpName() + operation.getVariantBindings().stream()
                    .map(binding -> binding.getOption().getValue())
                    .sorted()
                    .collect(Collectors.joining(", ", " (", ")"));
        }

        private static String norm(Operation operation) {
            if (operation.getMinNorm() == null || operation.getMaxNorm() == null) {
                return null;
            }
            return operation.getMinNorm().equals(operation.getMaxNorm())
                    ? "norma " + operation.getMinNorm()
                    : "norma " + operation.getMinNorm() + "–" + operation.getMaxNorm();
        }

        // ── groups of machines ──────────────────────────────────────────────

        private void copyGroups(List<Operation> chosen) {
            Map<OperationGroup, List<Operation>> bySource = chosen.stream()
                    .filter(from -> copies.containsKey(from.getId()))
                    .filter(from -> from.getOperationGroup() != null && !from.getOperationGroup().isArchived())
                    .collect(Collectors.groupingBy(Operation::getOperationGroup, LinkedHashMap::new, Collectors.toList()));
            Map<String, OperationGroup> present = groups.findByProduct_IdOrderByNameAsc(target.getId()).stream()
                    .filter(group -> !group.isArchived())
                    .collect(Collectors.toMap(group -> key(group.getName()), group -> group, (a, b) -> a));

            bySource.forEach((from, members) -> {
                OperationGroup mine = present.get(key(from.getName()));
                if (mine != null) {
                    joinPresent(from, mine, members);
                    return;
                }
                long machines = operations.findByOperationGroup_Id(from.getId()).stream()
                        .filter(member -> !member.isArchived()).count();
                if (members.size() == 1 && machines > 1) {
                    notes.add("Grupa „%s“ se ne pravi jer se preuzima samo jedna njena operacija.".formatted(from.getName()));
                    return;
                }
                OperationGroup group = groups.save(OperationGroup.builder()
                        .product(target).name(from.getName()).note(from.getNote()).build());
                Operation first = members.stream().filter(Operation::isGroupDefault).findFirst().orElse(members.getFirst());
                for (Operation member : members) {
                    Operation copy = copies.get(member.getId());
                    copy.setOperationGroup(group);
                    copy.setGroupDefault(member == first);
                }
                groupOf.put(from.getId(), group);
                groupRows.added().add(new Item(from.getName(), names(members)));
            });
        }

        /** The members of a group share count, step, values and conditions; only what fits goes in. */
        private void joinPresent(OperationGroup from, OperationGroup mine, List<Operation> members) {
            List<Operation> standing = operations.findByOperationGroup_Id(mine.getId());
            Operation profile = standing.isEmpty() ? null : standing.getFirst();
            boolean fits = profile != null && !profile.isConditional() && members.stream().allMatch(member -> {
                Operation copy = copies.get(member.getId());
                return !member.isConditional()
                        && Objects.equals(copy.getUnitsPerProduct(), profile.getUnitsPerProduct())
                        && copy.getBindingSignature().equals(profile.getBindingSignature());
            });
            if (!fits) {
                groupRows.skipped().add(new Item(from.getName(),
                        "grupa sa tim nazivom već postoji, a preuzete operacije se ne slažu sa njom — ostale su van grupe"));
                return;
            }
            for (Operation member : members) {
                Operation copy = copies.get(member.getId());
                copy.setSortOrder(profile.getSortOrder());
                copy.setOperationGroup(mine);
            }
            groupOf.put(from.getId(), mine);
            groupRows.added().add(new Item(mine.getName(), "u postojeću grupu: " + names(members)));
        }

        private static String names(List<Operation> members) {
            return members.stream().map(Operation::getOpName).collect(Collectors.joining(", "));
        }

        // ── conditions ──────────────────────────────────────────────────────

        private void copyConditions(List<Operation> chosen) {
            for (Operation from : chosen) {
                Operation copy = copies.get(from.getId());
                if (copy == null || !from.isConditional()) {
                    continue;
                }
                Map<String, OperationDependency> rows = new LinkedHashMap<>();
                List<String> lost = new ArrayList<>();
                for (OperationDependency dependency : from.getDependsOn()) {
                    List<OperationDependency> found = triggersFor(dependency, copy);
                    if (found.isEmpty()) {
                        lost.add(dependency.getOperationGroup() != null
                                ? dependency.getOperationGroup().getName()
                                : dependency.getOperation().getOpName());
                    }
                    found.forEach(row -> rows.put(row.triggerKey(), row));
                }
                rows.values().forEach(row -> {
                    row.setRequiredOperation(copy);
                    row.setProductId(target.getId());
                    copy.getDependsOn().add(row);
                });
                copy.setConditional(!rows.isEmpty());
                if (!lost.isEmpty()) {
                    notes.add(rows.isEmpty()
                            ? "„%s“ se preuzima bez uslova, jer nema operacije uz koju ide (%s)."
                                    .formatted(copy.getOpName(), String.join(", ", lost))
                            : "„%s“ se preuzima bez dela uslova (%s)."
                                    .formatted(copy.getOpName(), String.join(", ", lost)));
                }
            }
        }

        /** The same trigger on the target: the whole group, or those of its operations that are here. */
        private List<OperationDependency> triggersFor(OperationDependency dependency, Operation conditional) {
            OperationGroup group = dependency.getOperationGroup();
            if (group != null && groupOf.containsKey(group.getId())) {
                OperationGroup mine = groupOf.get(group.getId());
                // Read by key: the members were moved in this same transaction.
                return operations.findByOperationGroup_Id(mine.getId()).stream()
                        .allMatch(member -> member.isArchived() || mayTrigger(member, conditional))
                        ? List.of(OperationDependency.builder().operationGroup(mine).build())
                        : List.of();
            }
            return dependency.triggerOperations().stream()
                    .map(trigger -> operationOf.get(trigger.getId()))
                    .filter(Objects::nonNull)
                    .filter(trigger -> mayTrigger(trigger, conditional))
                    .map(trigger -> OperationDependency.builder().operation(trigger).build())
                    .toList();
        }

        /** The rules {@code OperationService.setDependencies} holds. */
        private static boolean mayTrigger(Operation trigger, Operation conditional) {
            return !trigger.isArchived() && !trigger.isConditional()
                    && (trigger.getBindingSignature().isEmpty()
                        || trigger.getBindingSignature().equals(conditional.getBindingSignature()));
        }

        // ── template operations ─────────────────────────────────────────────

        private void copyTemplates(List<ProductOperationTemplate> chosen) {
            if (chosen.isEmpty()) {
                return;
            }
            // Archived ones too: the unique index does not let their name be taken either.
            Map<String, ProductOperationTemplate> taken = new HashMap<>();
            Set<String> groupsHere = new HashSet<>();
            for (ProductOperationTemplate present : templates.findByProduct_IdOrderBySortOrderAscOpNameAsc(target.getId())) {
                taken.put(key(present.getOpName()), present);
                groupsHere.add(key(present.getGroupName()));
            }

            Map<Long, ProductOperationTemplate> mine = new HashMap<>();
            Map<ProductOperationTemplate, ProductOperationTemplate> fresh = new LinkedHashMap<>();
            Set<String> groupsMade = new HashSet<>();
            for (ProductOperationTemplate from : chosen) {
                ProductOperationTemplate present = taken.get(key(from.getOpName()));
                if (present != null) {
                    boolean live = Boolean.TRUE.equals(present.getIsActive());
                    templateRows.skipped().add(new Item(from.getOpName(),
                            live ? "već postoji" : "postoji u arhivi ovog proizvoda"));
                    if (live) {
                        mine.put(from.getId(), present);
                    }
                    continue;
                }
                VariantAttribute lost = from.getBindingAttributes().stream()
                        .map(ProductOperationTemplateBindingAttribute::getAttribute)
                        .filter(attribute -> !attributeOf.containsKey(attribute.getId()))
                        .findFirst().orElse(null);
                if (lost != null) {
                    templateRows.skipped().add(new Item(from.getOpName(),
                            "atribut „" + lost.getName() + "“ je arhiviran"));
                    continue;
                }

                // Members of a group share a condition, so a group already here is not joined by guessing.
                String group = key(from.getGroupName());
                boolean joins = !group.isEmpty() && !groupsHere.contains(group);
                ProductOperationTemplate copy = templates.save(ProductOperationTemplate.builder()
                        .product(target)
                        .opName(from.getOpName())
                        .description(from.getDescription())
                        .defaultMinNorm(from.getDefaultMinNorm())
                        .defaultMaxNorm(from.getDefaultMaxNorm())
                        .defaultUnitsPerProduct(from.getDefaultUnitsPerProduct())
                        .workCodeCategory(from.getWorkCodeCategory())
                        .normRequired(from.getNormRequired())
                        .sortOrder(from.getSortOrder())
                        .groupName(joins ? from.getGroupName() : null)
                        .build());
                if (joins) {
                    groupsMade.add(group);
                } else if (!group.isEmpty()) {
                    notes.add("Šablon „%s“ se preuzima van grupe, jer grupa „%s“ ovde već postoji."
                            .formatted(from.getOpName(), from.getGroupName()));
                }
                for (ProductOperationTemplateBindingAttribute binding : from.getBindingAttributes()) {
                    copy.getBindingAttributes().add(ProductOperationTemplateBindingAttribute.builder()
                            .operation(copy)
                            .attribute(attributeOf.get(binding.getAttribute().getId()))
                            .productId(target.getId())
                            .build());
                }
                mine.put(from.getId(), copy);
                fresh.put(from, copy);
                templateRows.added().add(new Item(copy.getOpName(), null));
            }

            for (String group : groupsMade) {
                List<ProductOperationTemplate> members = fresh.keySet().stream()
                        .filter(from -> key(from.getGroupName()).equals(group)).toList();
                fresh.get(members.stream().filter(from -> Boolean.TRUE.equals(from.getGroupDefault()))
                        .findFirst().orElse(members.getFirst())).setGroupDefault(true);
            }
            fresh.forEach((from, copy) -> copyTemplateCondition(from, copy, chosen, mine, groupsMade));
            templates.saveAll(fresh.values());
        }

        private void copyTemplateCondition(ProductOperationTemplate from, ProductOperationTemplate copy,
                                           List<ProductOperationTemplate> chosen,
                                           Map<Long, ProductOperationTemplate> mine, Set<String> groupsMade) {
            Map<String, ProductOperationTemplateDependency> rows = new LinkedHashMap<>();
            List<String> lost = new ArrayList<>();
            for (ProductOperationTemplateDependency dependency : from.getDependsOn()) {
                String group = dependency.getTriggerGroupName();
                List<ProductOperationTemplateDependency> found;
                if (group != null && groupsMade.contains(key(group))) {
                    found = List.of(ProductOperationTemplateDependency.builder().triggerGroupName(group).build());
                } else {
                    found = (group == null ? List.of(dependency.getOperation())
                            : chosen.stream().filter(member -> key(member.getGroupName()).equals(key(group))).toList())
                            .stream()
                            .map(trigger -> mine.get(trigger.getId()))
                            // No chains, as ProductOperationTemplateService holds it.
                            .filter(trigger -> trigger != null && !Boolean.TRUE.equals(trigger.getConditional()))
                            .map(trigger -> ProductOperationTemplateDependency.builder().operation(trigger).build())
                            .toList();
                }
                if (found.isEmpty()) {
                    lost.add(group != null ? group : dependency.getOperation().getOpName());
                }
                found.forEach(row -> rows.put(row.triggerKey(), row));
            }
            rows.values().forEach(row -> {
                row.setRequiredOperation(copy);
                row.setProductId(target.getId());
                copy.getDependsOn().add(row);
            });
            copy.setConditional(!rows.isEmpty());
            if (!lost.isEmpty()) {
                notes.add("Šablon „%s“ se preuzima bez uslova za: %s."
                        .formatted(copy.getOpName(), String.join(", ", lost)));
            }
        }
    }
}
