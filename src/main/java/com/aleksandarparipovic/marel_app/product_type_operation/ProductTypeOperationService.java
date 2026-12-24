package com.aleksandarparipovic.marel_app.product_type_operation;

import com.aleksandarparipovic.marel_app.common.ConflictException;
import com.aleksandarparipovic.marel_app.product_type.ProductType;
import com.aleksandarparipovic.marel_app.product_type.ProductTypeRepository;
import com.aleksandarparipovic.marel_app.product_type_operation.dto.ProductTypeOperationCreateRequest;
import com.aleksandarparipovic.marel_app.product_type_operation.dto.ProductTypeOperationDto;
import com.aleksandarparipovic.marel_app.product_type_operation.dto.ProductTypeOperationUpdateRequest;
import com.aleksandarparipovic.marel_app.variant_attribute.VariantAttribute;
import com.aleksandarparipovic.marel_app.variant_attribute.VariantAttributeRepository;
import com.aleksandarparipovic.marel_app.work_code.WorkCodeCategory;
import com.aleksandarparipovic.marel_app.work_code.repository.WorkCodeCategoryRepository;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * The operation TEMPLATE of a product type: a blueprint a new product may copy.
 *
 * <p><b>Names are unique per type</b>, case-insensitively — the same rule the
 * product level enforces, so a copy cannot collide with itself.
 *
 * <p><b>Archive or delete.</b> Retiring a template operation takes it off the
 * copy picker; deleting removes it for good. Either way the product operations
 * once copied from it stay entirely untouched (there is no link back — the copy
 * is a snapshot), so a delete is never blocked by use.
 */
@Service
@RequiredArgsConstructor
public class ProductTypeOperationService {

    private final ProductTypeOperationRepository repository;
    private final ProductTypeOperationDependencyRepository dependencyRepository;
    private final ProductTypeRepository typeRepository;
    private final VariantAttributeRepository variantAttributeRepository;
    private final WorkCodeCategoryRepository workCodeCategoryRepository;
    private final ProductTypeOperationMapper mapper;

    /** The whole template of a type, in order — for the admin screen. */
    @Transactional(readOnly = true)
    public List<ProductTypeOperationDto> listForType(Long productTypeId) {
        requireType(productTypeId);
        return repository.findByProductType_IdOrderBySortOrderAscOpNameAsc(productTypeId)
                .stream()
                .map(mapper::toDto)
                .toList();
    }

    @Transactional
    public ProductTypeOperationDto create(Long productTypeId, ProductTypeOperationCreateRequest request) {
        ProductType type = requireType(productTypeId);
        String opName = request.getOpName().trim();
        requireNameFree(productTypeId, opName, null);

        ProductTypeOperation operation = ProductTypeOperation.builder()
                .productType(type)
                .opName(opName)
                .description(blankToNull(request.getDescription()))
                .defaultMinNorm(request.getDefaultMinNorm())
                .defaultMaxNorm(request.getDefaultMaxNorm())
                .defaultUnitsPerProduct(request.getDefaultUnitsPerProduct())
                .workCodeCategory(resolveWorkCodeCategory(request.getWorkCodeCategoryId()))
                .normRequired(request.getNormRequired() == null || request.getNormRequired())
                .sortOrder(request.getSortOrder() != null ? request.getSortOrder() : 0)
                .isActive(true)
                .build();
        operation = repository.save(operation);

        if (request.getBindingAttributeIds() != null) {
            applyBindingAttributes(operation, request.getBindingAttributeIds());
        }
        // Uslov PRE grupe: u grupu se ulazi sa svojim uslovom, pa važe ista
        // pravila kao na proizvodu — bez uslova nasleđuje, sa drugačijim ne može.
        applyTriggers(operation, List.of(operation), blankToNull(request.getGroupName()),
                request.getTriggerIds(), request.getTriggerGroupNames());
        applyGroup(operation, request.getGroupName(), request.getGroupDefault());

        return mapper.toDto(repository.save(operation));
    }

    @Transactional
    public ProductTypeOperationDto update(Long id, ProductTypeOperationUpdateRequest request) {
        ProductTypeOperation operation = load(id);

        if (request.getOpName() != null) {
            String opName = request.getOpName().trim();
            if (opName.isEmpty()) {
                throw new IllegalArgumentException("Naziv operacije je obavezan.");
            }
            requireNameFree(operation.getProductType().getId(), opName, id);
            operation.setOpName(opName);
        }
        if (request.getDescription() != null) {
            operation.setDescription(blankToNull(request.getDescription()));
        }
        // Sent, not "non-null": an emptied field arrives as an explicit null and is cleared.
        if (request.isDefaultMinNormSent()) {
            operation.setDefaultMinNorm(request.getDefaultMinNorm());
        }
        if (request.isDefaultMaxNormSent()) {
            operation.setDefaultMaxNorm(request.getDefaultMaxNorm());
        }
        if (request.isDefaultUnitsPerProductSent()) {
            operation.setDefaultUnitsPerProduct(request.getDefaultUnitsPerProduct());
        }
        if (request.isWorkCodeCategoryIdSent()) {
            operation.setWorkCodeCategory(resolveWorkCodeCategory(request.getWorkCodeCategoryId()));
        }
        if (request.getNormRequired() != null) {
            operation.setNormRequired(request.getNormRequired());
        }
        if (request.getSortOrder() != null) {
            operation.setSortOrder(request.getSortOrder());
        }
        if (request.getActive() != null) {
            operation.setIsActive(request.getActive());
        }

        if (request.getBindingAttributeIds() != null) {
            applyBindingAttributes(operation, request.getBindingAttributeIds());
        }
        String groupName = request.getGroupName() != null
                ? blankToNull(request.getGroupName())
                : operation.getGroupName();
        if (request.getTriggerIds() != null || request.getTriggerGroupNames() != null) {
            // Ostaje u svojoj grupi → uslov važi za sve njene članove. Ulazi,
            // izlazi ili prelazi → menja se samo ona, pa tek onda grupa.
            boolean staysInGroup = groupName != null && operation.getGroupName() != null
                    && sameGroupName(groupName, operation.getGroupName());
            applyTriggers(operation,
                    staysInGroup ? groupMembers(operation.getProductType().getId(), groupName) : List.of(operation),
                    groupName, request.getTriggerIds(), request.getTriggerGroupNames());
        }
        if (request.getGroupName() != null || request.getGroupDefault() != null) {
            applyGroup(operation, groupName, request.getGroupDefault());
        }

        return mapper.toDto(repository.save(operation));
    }

    // ── V90: binding bez vrednosti, grupa, zavisnosti ─────────────────────────

    /**
     * Zamena cele liste atributa koji operaciju određuju. Bez vrednosti —
     * vrednost (opcija) se bira tek pri kopiranju na konkretan proizvod.
     */
    private void applyBindingAttributes(ProductTypeOperation operation, List<Long> attributeIds) {
        Long typeId = operation.getProductType().getId();
        Map<Long, VariantAttribute> byId = new LinkedHashMap<>();
        for (Long attributeId : attributeIds) {
            if (attributeId == null || byId.containsKey(attributeId)) {
                continue;
            }
            VariantAttribute attribute = variantAttributeRepository.findById(attributeId)
                    .orElseThrow(() -> new EntityNotFoundException(
                            "Varijantni atribut nije pronađen: " + attributeId));
            if (attribute.getProductType() == null || !attribute.getProductType().getId().equals(typeId)) {
                throw new IllegalArgumentException(
                        "Atribut „" + attribute.getName() + "“ ne pripada ovom tipu.");
            }
            if (attribute.isArchived()) {
                throw new IllegalArgumentException(
                        "Atribut „" + attribute.getName() + "“ je arhiviran i ne ulazi u šablon.");
            }
            byId.put(attributeId, attribute);
        }
        // Delta, ne clear-pa-dodaj: Hibernate flush-uje INSERT pre DELETE, pa bi
        // ponovno dodavanje istog atributa palo na uq_ptoba_operation_attr.
        operation.getBindingAttributes()
                .removeIf(row -> !byId.containsKey(row.getAttribute().getId()));
        java.util.Set<Long> present = operation.getBindingAttributes().stream()
                .map(row -> row.getAttribute().getId())
                .collect(java.util.stream.Collectors.toSet());
        for (VariantAttribute attribute : byId.values()) {
            if (present.contains(attribute.getId())) {
                continue;
            }
            operation.getBindingAttributes().add(ProductTypeOperationBindingAttribute.builder()
                    .operation(operation)
                    .attribute(attribute)
                    .productTypeId(typeId)
                    .build());
        }
    }

    /**
     * Postavlja ili skida template grupu zamenjivih mašina — grupa je NAZIV
     * koji članovi dele, bez svoje tabele (kopija pravi jednu živu grupu po
     * nazivu). Default: {@code wantsDefault=true} prebacuje radio na ovog
     * člana; inače ga dobija prvi član grupe, pa grupa nikad ne stoji bez
     * defaulta. Ogledalo OperationGroupService pravila, skrojeno za nacrt.
     */
    private void applyGroup(ProductTypeOperation operation, String rawGroupName, Boolean wantsDefault) {
        String name = blankToNull(rawGroupName);
        Long typeId = operation.getProductType().getId();
        String previous = operation.getGroupName();
        boolean wasDefault = Boolean.TRUE.equals(operation.getGroupDefault());

        if (name == null) {
            if (Boolean.TRUE.equals(wantsDefault)) {
                throw new IllegalArgumentException("Operacija bez grupe ne može biti default grupe.");
            }
            if (previous == null) {
                return;
            }
            requireNotLastOfTriggerGroup(operation, previous);
            operation.setGroupName(null);
            operation.setGroupDefault(false);
            if (wasDefault) {
                // Parcijalni unique (ux_pto_one_group_default) nije deferrable:
                // stari default mora iz baze PRE nego što radio pređe dalje —
                // ista dva koraka kao OperationGroupService.setDefault.
                repository.saveAndFlush(operation);
                promoteDefault(typeId, previous, operation.getId());
            }
            return;
        }

        boolean movingGroups = previous != null && !sameGroupName(previous, name);
        if (movingGroups) {
            requireNotLastOfTriggerGroup(operation, previous);
        }
        if (previous == null || movingGroups) {
            joinGroupsCondition(operation, name);
        }
        if (movingGroups && wasDefault) {
            operation.setGroupDefault(false);
            repository.saveAndFlush(operation);
            promoteDefault(typeId, previous, operation.getId());
        }
        operation.setGroupName(name);

        List<ProductTypeOperation> others = groupMembers(typeId, name).stream()
                .filter(m -> !m.getId().equals(operation.getId()))
                .toList();
        boolean othersHaveDefault = others.stream().anyMatch(m -> Boolean.TRUE.equals(m.getGroupDefault()));

        if (Boolean.TRUE.equals(wantsDefault)) {
            for (ProductTypeOperation member : others) {
                if (Boolean.TRUE.equals(member.getGroupDefault())) {
                    member.setGroupDefault(false);
                    repository.saveAndFlush(member);
                }
            }
            operation.setGroupDefault(true);
        } else if (!othersHaveDefault && !Boolean.TRUE.equals(operation.getGroupDefault())) {
            // Prvi član grupe: grupa ne stoji bez defaulta.
            operation.setGroupDefault(true);
        }
    }

    /** Grupa ostala bez defaulta — radio prelazi na prvog preostalog člana. */
    private void promoteDefault(Long typeId, String groupName, Long excludeId) {
        groupMembers(typeId, groupName).stream()
                .filter(m -> !m.getId().equals(excludeId))
                .min(Comparator.comparing(ProductTypeOperation::getSortOrder,
                                Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(ProductTypeOperation::getId))
                .ifPresent(next -> {
                    next.setGroupDefault(true);
                    repository.saveAndFlush(next);
                });
    }

    private List<ProductTypeOperation> groupMembers(Long typeId, String groupName) {
        return repository.findGroupMembers(typeId, groupName.trim());
    }

    private static boolean sameGroupName(String a, String b) {
        return a.trim().toLowerCase(java.util.Locale.ROOT).equals(b.trim().toLowerCase(java.util.Locale.ROOT));
    }

    /**
     * Ulazak u grupu, ista pravila kao na proizvodu (vlasnik 2026-12-10): svi
     * članovi nose iste okidače. Operacija bez uslova nasleđuje uslov grupe,
     * drugačiji uslov se odbija, lanci nisu dozvoljeni.
     */
    private void joinGroupsCondition(ProductTypeOperation operation, String groupName) {
        Long typeId = operation.getProductType().getId();
        List<ProductTypeOperationDependency> waitingOnGroup =
                dependencyRepository.findByProductTypeIdAndTriggerGroupNameIgnoreCase(typeId, groupName);
        if (!waitingOnGroup.isEmpty() && Boolean.TRUE.equals(operation.getConditional())) {
            throw new ConflictException("Od grupe „" + groupName
                    + "“ zavisi druga operacija — uslovna ne može u nju, lanci zavisnosti nisu dozvoljeni.");
        }
        ProductTypeOperation profile = groupMembers(typeId, groupName).stream()
                .filter(m -> !m.getId().equals(operation.getId()))
                .findFirst().orElse(null);
        if (profile != null) {
            if (operation.getDependsOn().isEmpty() && !profile.getDependsOn().isEmpty()) {
                if (dependencyRepository.existsByOperation_Id(operation.getId())) {
                    throw new ConflictException("Grupa „" + groupName + "“ je uslovna, a „" + operation.getOpName()
                            + "“ je okidač drugoj uslovnoj operaciji — lanci zavisnosti nisu dozvoljeni.");
                }
                for (ProductTypeOperationDependency row : profile.getDependsOn()) {
                    operation.getDependsOn().add(ProductTypeOperationDependency.builder()
                            .operation(row.getOperation())
                            .triggerGroupName(row.getTriggerGroupName())
                            .requiredOperation(operation)
                            .productTypeId(typeId)
                            .build());
                }
                operation.setConditional(true);
            } else if (!triggerKeys(operation).equals(triggerKeys(profile))) {
                throw new ConflictException("Članovi grupe moraju imati iste uslove kao grupa „" + groupName + "“.");
            }
        }
        // Uslov uz celu grupu već pokriva svaku njenu mašinu.
        for (ProductTypeOperationDependency onGroup : waitingOnGroup) {
            ProductTypeOperation conditional = onGroup.getRequiredOperation();
            if (conditional.getDependsOn().removeIf(d -> d.getOperation() != null
                    && d.getOperation().getId().equals(operation.getId()))) {
                repository.save(conditional);
            }
        }
    }

    /** Grupa je ovde naziv: kad izađe poslednji član, uslov uz nju ne bi pokazivao ni na šta. */
    private void requireNotLastOfTriggerGroup(ProductTypeOperation operation, String groupName) {
        Long typeId = operation.getProductType().getId();
        boolean last = groupMembers(typeId, groupName).stream().allMatch(m -> m.getId().equals(operation.getId()));
        if (!last) {
            return;
        }
        List<ProductTypeOperationDependency> waiting =
                dependencyRepository.findByProductTypeIdAndTriggerGroupNameIgnoreCase(typeId, groupName);
        if (!waiting.isEmpty()) {
            throw new ConflictException("Ovo je poslednja operacija grupe „" + groupName + "“, a od grupe zavisi: "
                    + waiting.stream().map(d -> "„" + d.getRequiredOperation().getOpName() + "“").distinct().sorted()
                            .collect(java.util.stream.Collectors.joining(", "))
                    + ". Prvo skinite uslov.");
        }
    }

    private static java.util.Set<String> triggerKeys(ProductTypeOperation operation) {
        return operation.getDependsOn().stream()
                .map(ProductTypeOperationDependency::triggerKey)
                .collect(java.util.stream.Collectors.toSet());
    }

    /**
     * Postavlja okidače USLOVNE template operacije — cela lista odjednom,
     * prazna lista vraća u običnu. Ista pravila kao na proizvodu (V89, V100):
     * okidač istog tipa — operacija ili cela grupa — nije sâm uslovan, bez
     * lanaca. Flag {@code is_conditional} ⇔ „lista nije prazna" — nigde se ne
     * pali ručno.
     *
     * @param targets   kome se uslov upisuje: sama operacija, ili svi članovi njene grupe
     * @param ownGroup  grupa u kojoj operacija ostaje posle ove izmene; null = bez grupe
     */
    private void applyTriggers(ProductTypeOperation operation, List<ProductTypeOperation> targets, String ownGroup,
                               List<Long> triggerOperationIds, List<String> triggerGroupNames) {
        Long typeId = operation.getProductType().getId();
        Map<String, ProductTypeOperationDependency> wanted = new LinkedHashMap<>();
        java.util.Set<Long> coveredByGroup = new java.util.HashSet<>();

        for (String raw : triggerGroupNames == null ? List.<String>of() : triggerGroupNames) {
            String name = blankToNull(raw);
            if (name == null) {
                continue;
            }
            if (ownGroup != null && sameGroupName(ownGroup, name)) {
                throw new IllegalArgumentException("Grupa „" + name + "“ ne može zavisiti sama od sebe.");
            }
            List<ProductTypeOperation> members = groupMembers(typeId, name);
            if (members.isEmpty()) {
                throw new IllegalArgumentException("Grupa „" + name + "“ ne postoji u ovom šablonu.");
            }
            if (members.stream().anyMatch(m -> Boolean.TRUE.equals(m.getConditional()))) {
                throw new IllegalArgumentException(
                        "Grupa „" + name + "“ je i sâma uslovna — lanci zavisnosti nisu dozvoljeni.");
            }
            members.forEach(m -> coveredByGroup.add(m.getId()));
            wanted.put(ProductTypeOperationDependency.groupKey(name), ProductTypeOperationDependency.builder()
                    .triggerGroupName(members.getFirst().getGroupName()).build());
        }

        for (Long triggerId : triggerOperationIds == null ? List.<Long>of()
                : triggerOperationIds.stream().filter(Objects::nonNull).distinct().toList()) {
            if (coveredByGroup.contains(triggerId)) {
                continue;
            }
            if (triggerId.equals(operation.getId())) {
                throw new IllegalArgumentException("Operacija ne može zavisiti od same sebe.");
            }
            ProductTypeOperation trigger = load(triggerId);
            if (!trigger.getProductType().getId().equals(typeId)) {
                throw new IllegalArgumentException(
                        "Okidač „" + trigger.getOpName() + "“ ne pripada istom tipu.");
            }
            if (ownGroup != null && trigger.getGroupName() != null && sameGroupName(ownGroup, trigger.getGroupName())) {
                throw new IllegalArgumentException("Okidač „" + trigger.getOpName()
                        + "“ je u istoj grupi — grupa ne može zavisiti sama od sebe.");
            }
            if (Boolean.TRUE.equals(trigger.getConditional())) {
                throw new IllegalArgumentException(
                        "Okidač „" + trigger.getOpName() + "“ je i sâm uslovna operacija — lanci zavisnosti nisu dozvoljeni.");
            }
            wanted.put("o" + triggerId, ProductTypeOperationDependency.builder().operation(trigger).build());
        }

        if (!wanted.isEmpty()) {
            for (ProductTypeOperation target : targets) {
                if (dependencyRepository.existsByOperation_Id(target.getId())) {
                    throw new IllegalArgumentException(target.getId().equals(operation.getId())
                            ? "Operacija je već okidač drugoj uslovnoj operaciji — lanci zavisnosti nisu dozvoljeni."
                            : "„" + target.getOpName() + "“ iz iste grupe je okidač drugoj uslovnoj operaciji"
                                    + " — lanci zavisnosti nisu dozvoljeni.");
                }
            }
            if (ownGroup != null && !dependencyRepository
                    .findByProductTypeIdAndTriggerGroupNameIgnoreCase(typeId, ownGroup).isEmpty()) {
                throw new IllegalArgumentException("Grupa „" + ownGroup
                        + "“ je okidač drugoj uslovnoj operaciji — lanci zavisnosti nisu dozvoljeni.");
            }
        }

        for (ProductTypeOperation target : targets) {
            // Delta, ne clear-pa-dodaj: UI šalje CELU listu pri svakom PATCH-u, a
            // Hibernate flush-uje INSERT pre DELETE — isti okidač bi pao na
            // uq_ptod_pair / uq_ptod_group_pair. Skinuti odu, samo novi se dodaju.
            target.getDependsOn().removeIf(row -> !wanted.containsKey(row.triggerKey()));
            java.util.Set<String> present = triggerKeys(target);
            wanted.forEach((key, row) -> {
                if (!present.contains(key)) {
                    target.getDependsOn().add(ProductTypeOperationDependency.builder()
                            .operation(row.getOperation())
                            .triggerGroupName(row.getTriggerGroupName())
                            .requiredOperation(target)
                            .productTypeId(typeId)
                            .build());
                }
            });
            target.setConditional(!wanted.isEmpty());
            repository.save(target);
        }
    }

    /** Deactivate. The template leaves the copy picker; products already copied are untouched. */
    @Transactional
    public void deactivate(Long id) {
        ProductTypeOperation operation = load(id);
        operation.setIsActive(false);
        repository.save(operation);
    }

    @Transactional
    public void restore(Long id) {
        ProductTypeOperation operation = load(id);
        operation.setIsActive(true);
        repository.save(operation);
    }

    /**
     * Trajno brisanje template operacije — dozvoljeno UVEK: proizvod koji ju je
     * preuzeo nosi nezavisnu kopiju (nijedan red van šablona ne pokazuje na
     * product_type_operations), pa brisanje dira samo sam šablon:
     * <ul>
     *   <li>uslovne kojima je ovo bio okidač gube taj par; kojoj ne ostane
     *       nijedan okidač, vraća se u običnu (flag ⇔ lista nije prazna); isto
     *       važi za uslov uz celu grupu kad se briše njen poslednji član (V100);</li>
     *   <li>ako je bila default grupe, radio prelazi na prvog preostalog člana;</li>
     *   <li>njeni binding-atributi i sopstveni okidači odlaze kaskadom.</li>
     * </ul>
     */
    @Transactional
    public void delete(Long id) {
        ProductTypeOperation operation = load(id);
        Long typeId = operation.getProductType().getId();

        List<ProductTypeOperationDependency> orphaned =
                new java.util.ArrayList<>(dependencyRepository.findByOperation_Id(id));
        if (operation.getGroupName() != null && groupMembers(typeId, operation.getGroupName()).size() == 1) {
            orphaned.addAll(dependencyRepository.findByProductTypeIdAndTriggerGroupNameIgnoreCase(
                    typeId, operation.getGroupName()));
        }
        for (ProductTypeOperationDependency row : orphaned) {
            ProductTypeOperation conditional = row.getRequiredOperation();
            conditional.getDependsOn().removeIf(r -> r.getId().equals(row.getId()));
            conditional.setConditional(!conditional.getDependsOn().isEmpty());
            repository.saveAndFlush(conditional);
        }

        if (operation.getGroupName() != null && Boolean.TRUE.equals(operation.getGroupDefault())) {
            // Prvo skini default sa brisane (parcijalni unique), pa promoviši.
            String groupName = operation.getGroupName();
            operation.setGroupDefault(false);
            repository.saveAndFlush(operation);
            promoteDefault(typeId, groupName, id);
        }

        repository.delete(operation);
        repository.flush();
    }

    private ProductTypeOperation load(Long id) {
        return repository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Operacija tipa nije pronađena: " + id));
    }

    private ProductType requireType(Long productTypeId) {
        return typeRepository.findById(productTypeId)
                .orElseThrow(() -> new EntityNotFoundException("Tip proizvoda nije pronađen: " + productTypeId));
    }

    private WorkCodeCategory resolveWorkCodeCategory(Long id) {
        if (id == null) {
            return null;
        }
        return workCodeCategoryRepository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Kategorija radnog koda nije pronađena: " + id));
    }

    private void requireNameFree(Long productTypeId, String opName, Long excludeId) {
        if (opName != null && repository.opNameTakenInTypeByAnother(productTypeId, opName, excludeId)) {
            throw new ConflictException("Operacija sa tim nazivom već postoji na ovom tipu.");
        }
    }

    private static String blankToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
