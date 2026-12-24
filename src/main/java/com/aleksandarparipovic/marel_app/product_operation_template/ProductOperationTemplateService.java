package com.aleksandarparipovic.marel_app.product_operation_template;

import com.aleksandarparipovic.marel_app.common.ConflictException;
import com.aleksandarparipovic.marel_app.product.Product;
import com.aleksandarparipovic.marel_app.product.repository.ProductRepository;
import com.aleksandarparipovic.marel_app.product_operation_template.dto.ProductOperationTemplateCreateRequest;
import com.aleksandarparipovic.marel_app.product_operation_template.dto.ProductOperationTemplateDto;
import com.aleksandarparipovic.marel_app.product_operation_template.dto.ProductOperationTemplateUpdateRequest;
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
 * A product's TEMPLATE operations: "Montaža {Navrtka} navrtke", defined once and
 * turned into real operations by picking the attribute values. The rules are the
 * ones a type's template had (V37–V100), with the product as the owner.
 *
 * <p><b>Names are unique per product</b>, case-insensitively.
 *
 * <p><b>Archive or delete.</b> Retiring a template takes it off the picker;
 * deleting removes it for good. Either way the operations once made from it stay
 * untouched (there is no link back — each is a snapshot), so a delete is never
 * blocked by use.
 */
@Service
@RequiredArgsConstructor
public class ProductOperationTemplateService {

    private final ProductOperationTemplateRepository repository;
    private final ProductOperationTemplateDependencyRepository dependencyRepository;
    private final ProductRepository productRepository;
    private final VariantAttributeRepository variantAttributeRepository;
    private final WorkCodeCategoryRepository workCodeCategoryRepository;
    private final ProductOperationTemplateMapper mapper;

    /** The whole template of a product, in order. */
    @Transactional(readOnly = true)
    public List<ProductOperationTemplateDto> listForProduct(Long productId) {
        requireProduct(productId);
        return repository.findByProduct_IdOrderBySortOrderAscOpNameAsc(productId)
                .stream()
                .map(mapper::toDto)
                .toList();
    }

    @Transactional
    public ProductOperationTemplateDto create(Long productId, ProductOperationTemplateCreateRequest request) {
        Product product = requireProduct(productId);
        String opName = request.getOpName().trim();
        requireNameFree(productId, opName, null);

        ProductOperationTemplate operation = ProductOperationTemplate.builder()
                .product(product)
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
    public ProductOperationTemplateDto update(Long id, ProductOperationTemplateUpdateRequest request) {
        ProductOperationTemplate operation = load(id);

        if (request.getOpName() != null) {
            String opName = request.getOpName().trim();
            if (opName.isEmpty()) {
                throw new IllegalArgumentException("Naziv operacije je obavezan.");
            }
            requireNameFree(operation.getProduct().getId(), opName, id);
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
                    staysInGroup ? groupMembers(operation.getProduct().getId(), groupName) : List.of(operation),
                    groupName, request.getTriggerIds(), request.getTriggerGroupNames());
        }
        if (request.getGroupName() != null || request.getGroupDefault() != null) {
            applyGroup(operation, groupName, request.getGroupDefault());
        }

        return mapper.toDto(repository.save(operation));
    }

    // ── binding bez vrednosti, grupa, zavisnosti ─────────────────────────

    /**
     * Zamena cele liste atributa koji operaciju određuju. Bez vrednosti —
     * vrednost (opcija) se bira tek pri kopiranju na konkretan proizvod.
     */
    private void applyBindingAttributes(ProductOperationTemplate operation, List<Long> attributeIds) {
        Long productId = operation.getProduct().getId();
        Map<Long, VariantAttribute> byId = new LinkedHashMap<>();
        for (Long attributeId : attributeIds) {
            if (attributeId == null || byId.containsKey(attributeId)) {
                continue;
            }
            VariantAttribute attribute = variantAttributeRepository.findById(attributeId)
                    .orElseThrow(() -> new EntityNotFoundException(
                            "Varijantni atribut nije pronađen: " + attributeId));
            if (attribute.getProduct() == null || !attribute.getProduct().getId().equals(productId)) {
                throw new IllegalArgumentException(
                        "Atribut „" + attribute.getName() + "“ ne pripada ovom proizvodu.");
            }
            if (attribute.isArchived()) {
                throw new IllegalArgumentException(
                        "Atribut „" + attribute.getName() + "“ je arhiviran i ne ulazi u šablon.");
            }
            byId.put(attributeId, attribute);
        }
        // Delta, ne clear-pa-dodaj: Hibernate flush-uje INSERT pre DELETE, pa bi
        // ponovno dodavanje istog atributa palo na uq_pota_template_attribute.
        operation.getBindingAttributes()
                .removeIf(row -> !byId.containsKey(row.getAttribute().getId()));
        java.util.Set<Long> present = operation.getBindingAttributes().stream()
                .map(row -> row.getAttribute().getId())
                .collect(java.util.stream.Collectors.toSet());
        for (VariantAttribute attribute : byId.values()) {
            if (present.contains(attribute.getId())) {
                continue;
            }
            operation.getBindingAttributes().add(ProductOperationTemplateBindingAttribute.builder()
                    .operation(operation)
                    .attribute(attribute)
                    .productId(productId)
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
    private void applyGroup(ProductOperationTemplate operation, String rawGroupName, Boolean wantsDefault) {
        String name = blankToNull(rawGroupName);
        Long productId = operation.getProduct().getId();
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
                // Parcijalni unique (ux_pot_one_group_default) nije deferrable:
                // stari default mora iz baze PRE nego što radio pređe dalje —
                // ista dva koraka kao OperationGroupService.setDefault.
                repository.saveAndFlush(operation);
                promoteDefault(productId, previous, operation.getId());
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
            promoteDefault(productId, previous, operation.getId());
        }
        operation.setGroupName(name);

        List<ProductOperationTemplate> others = groupMembers(productId, name).stream()
                .filter(m -> !m.getId().equals(operation.getId()))
                .toList();
        boolean othersHaveDefault = others.stream().anyMatch(m -> Boolean.TRUE.equals(m.getGroupDefault()));

        if (Boolean.TRUE.equals(wantsDefault)) {
            for (ProductOperationTemplate member : others) {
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
    private void promoteDefault(Long productId, String groupName, Long excludeId) {
        groupMembers(productId, groupName).stream()
                .filter(m -> !m.getId().equals(excludeId))
                .min(Comparator.comparing(ProductOperationTemplate::getSortOrder,
                                Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(ProductOperationTemplate::getId))
                .ifPresent(next -> {
                    next.setGroupDefault(true);
                    repository.saveAndFlush(next);
                });
    }

    private List<ProductOperationTemplate> groupMembers(Long productId, String groupName) {
        return repository.findGroupMembers(productId, groupName.trim());
    }

    private static boolean sameGroupName(String a, String b) {
        return a.trim().toLowerCase(java.util.Locale.ROOT).equals(b.trim().toLowerCase(java.util.Locale.ROOT));
    }

    /**
     * Ulazak u grupu, ista pravila kao na proizvodu (vlasnik 2026-12-10): svi
     * članovi nose iste okidače. Operacija bez uslova nasleđuje uslov grupe,
     * drugačiji uslov se odbija, lanci nisu dozvoljeni.
     */
    private void joinGroupsCondition(ProductOperationTemplate operation, String groupName) {
        Long productId = operation.getProduct().getId();
        List<ProductOperationTemplateDependency> waitingOnGroup =
                dependencyRepository.findByProductIdAndTriggerGroupNameIgnoreCase(productId, groupName);
        if (!waitingOnGroup.isEmpty() && Boolean.TRUE.equals(operation.getConditional())) {
            throw new ConflictException("Od grupe „" + groupName
                    + "“ zavisi druga operacija — uslovna ne može u nju, lanci zavisnosti nisu dozvoljeni.");
        }
        ProductOperationTemplate profile = groupMembers(productId, groupName).stream()
                .filter(m -> !m.getId().equals(operation.getId()))
                .findFirst().orElse(null);
        if (profile != null) {
            if (operation.getDependsOn().isEmpty() && !profile.getDependsOn().isEmpty()) {
                if (dependencyRepository.existsByOperation_Id(operation.getId())) {
                    throw new ConflictException("Grupa „" + groupName + "“ je uslovna, a „" + operation.getOpName()
                            + "“ je okidač drugoj uslovnoj operaciji — lanci zavisnosti nisu dozvoljeni.");
                }
                for (ProductOperationTemplateDependency row : profile.getDependsOn()) {
                    operation.getDependsOn().add(ProductOperationTemplateDependency.builder()
                            .operation(row.getOperation())
                            .triggerGroupName(row.getTriggerGroupName())
                            .requiredOperation(operation)
                            .productId(productId)
                            .build());
                }
                operation.setConditional(true);
            } else if (!triggerKeys(operation).equals(triggerKeys(profile))) {
                throw new ConflictException("Članovi grupe moraju imati iste uslove kao grupa „" + groupName + "“.");
            }
        }
        // Uslov uz celu grupu već pokriva svaku njenu mašinu.
        for (ProductOperationTemplateDependency onGroup : waitingOnGroup) {
            ProductOperationTemplate conditional = onGroup.getRequiredOperation();
            if (conditional.getDependsOn().removeIf(d -> d.getOperation() != null
                    && d.getOperation().getId().equals(operation.getId()))) {
                repository.save(conditional);
            }
        }
    }

    /** Grupa je ovde naziv: kad izađe poslednji član, uslov uz nju ne bi pokazivao ni na šta. */
    private void requireNotLastOfTriggerGroup(ProductOperationTemplate operation, String groupName) {
        Long productId = operation.getProduct().getId();
        boolean last = groupMembers(productId, groupName).stream().allMatch(m -> m.getId().equals(operation.getId()));
        if (!last) {
            return;
        }
        List<ProductOperationTemplateDependency> waiting =
                dependencyRepository.findByProductIdAndTriggerGroupNameIgnoreCase(productId, groupName);
        if (!waiting.isEmpty()) {
            throw new ConflictException("Ovo je poslednja operacija grupe „" + groupName + "“, a od grupe zavisi: "
                    + waiting.stream().map(d -> "„" + d.getRequiredOperation().getOpName() + "“").distinct().sorted()
                            .collect(java.util.stream.Collectors.joining(", "))
                    + ". Prvo skinite uslov.");
        }
    }

    private static java.util.Set<String> triggerKeys(ProductOperationTemplate operation) {
        return operation.getDependsOn().stream()
                .map(ProductOperationTemplateDependency::triggerKey)
                .collect(java.util.stream.Collectors.toSet());
    }

    /**
     * Postavlja okidače USLOVNE template operacije — cela lista odjednom,
     * prazna lista vraća u običnu. Ista pravila kao na proizvodu:
     * okidač istog proizvoda — operacija ili cela grupa — nije sâm uslovan, bez
     * lanaca. Flag {@code is_conditional} ⇔ „lista nije prazna" — nigde se ne
     * pali ručno.
     *
     * @param targets   kome se uslov upisuje: sama operacija, ili svi članovi njene grupe
     * @param ownGroup  grupa u kojoj operacija ostaje posle ove izmene; null = bez grupe
     */
    private void applyTriggers(ProductOperationTemplate operation, List<ProductOperationTemplate> targets, String ownGroup,
                               List<Long> triggerOperationIds, List<String> triggerGroupNames) {
        Long productId = operation.getProduct().getId();
        Map<String, ProductOperationTemplateDependency> wanted = new LinkedHashMap<>();
        java.util.Set<Long> coveredByGroup = new java.util.HashSet<>();

        for (String raw : triggerGroupNames == null ? List.<String>of() : triggerGroupNames) {
            String name = blankToNull(raw);
            if (name == null) {
                continue;
            }
            if (ownGroup != null && sameGroupName(ownGroup, name)) {
                throw new IllegalArgumentException("Grupa „" + name + "“ ne može zavisiti sama od sebe.");
            }
            List<ProductOperationTemplate> members = groupMembers(productId, name);
            if (members.isEmpty()) {
                throw new IllegalArgumentException("Grupa „" + name + "“ ne postoji u ovom šablonu.");
            }
            if (members.stream().anyMatch(m -> Boolean.TRUE.equals(m.getConditional()))) {
                throw new IllegalArgumentException(
                        "Grupa „" + name + "“ je i sâma uslovna — lanci zavisnosti nisu dozvoljeni.");
            }
            members.forEach(m -> coveredByGroup.add(m.getId()));
            wanted.put(ProductOperationTemplateDependency.groupKey(name), ProductOperationTemplateDependency.builder()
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
            ProductOperationTemplate trigger = load(triggerId);
            if (!trigger.getProduct().getId().equals(productId)) {
                throw new IllegalArgumentException(
                        "Okidač „" + trigger.getOpName() + "“ ne pripada istom proizvodu.");
            }
            if (ownGroup != null && trigger.getGroupName() != null && sameGroupName(ownGroup, trigger.getGroupName())) {
                throw new IllegalArgumentException("Okidač „" + trigger.getOpName()
                        + "“ je u istoj grupi — grupa ne može zavisiti sama od sebe.");
            }
            if (Boolean.TRUE.equals(trigger.getConditional())) {
                throw new IllegalArgumentException(
                        "Okidač „" + trigger.getOpName() + "“ je i sâm uslovna operacija — lanci zavisnosti nisu dozvoljeni.");
            }
            wanted.put("o" + triggerId, ProductOperationTemplateDependency.builder().operation(trigger).build());
        }

        if (!wanted.isEmpty()) {
            for (ProductOperationTemplate target : targets) {
                if (dependencyRepository.existsByOperation_Id(target.getId())) {
                    throw new IllegalArgumentException(target.getId().equals(operation.getId())
                            ? "Operacija je već okidač drugoj uslovnoj operaciji — lanci zavisnosti nisu dozvoljeni."
                            : "„" + target.getOpName() + "“ iz iste grupe je okidač drugoj uslovnoj operaciji"
                                    + " — lanci zavisnosti nisu dozvoljeni.");
                }
            }
            if (ownGroup != null && !dependencyRepository
                    .findByProductIdAndTriggerGroupNameIgnoreCase(productId, ownGroup).isEmpty()) {
                throw new IllegalArgumentException("Grupa „" + ownGroup
                        + "“ je okidač drugoj uslovnoj operaciji — lanci zavisnosti nisu dozvoljeni.");
            }
        }

        for (ProductOperationTemplate target : targets) {
            // Delta, ne clear-pa-dodaj: UI šalje CELU listu pri svakom PATCH-u, a
            // Hibernate flush-uje INSERT pre DELETE — isti okidač bi pao na
            // uq_potd_pair / uq_potd_group_pair. Skinuti odu, samo novi se dodaju.
            target.getDependsOn().removeIf(row -> !wanted.containsKey(row.triggerKey()));
            java.util.Set<String> present = triggerKeys(target);
            wanted.forEach((key, row) -> {
                if (!present.contains(key)) {
                    target.getDependsOn().add(ProductOperationTemplateDependency.builder()
                            .operation(row.getOperation())
                            .triggerGroupName(row.getTriggerGroupName())
                            .requiredOperation(target)
                            .productId(productId)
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
        ProductOperationTemplate operation = load(id);
        operation.setIsActive(false);
        repository.save(operation);
    }

    @Transactional
    public void restore(Long id) {
        ProductOperationTemplate operation = load(id);
        operation.setIsActive(true);
        repository.save(operation);
    }

    /**
     * Trajno brisanje template operacije — dozvoljeno UVEK: proizvod koji ju je
     * preuzeo nosi nezavisnu kopiju (nijedan red van šablona ne pokazuje na
     * product_operation_templates), pa brisanje dira samo sam šablon:
     * <ul>
     *   <li>uslovne kojima je ovo bio okidač gube taj par; kojoj ne ostane
     *       nijedan okidač, vraća se u običnu (flag ⇔ lista nije prazna); isto
     *       važi za uslov uz celu grupu kad se briše njen poslednji član;</li>
     *   <li>ako je bila default grupe, radio prelazi na prvog preostalog člana;</li>
     *   <li>njeni binding-atributi i sopstveni okidači odlaze kaskadom.</li>
     * </ul>
     */
    @Transactional
    public void delete(Long id) {
        ProductOperationTemplate operation = load(id);
        Long productId = operation.getProduct().getId();

        List<ProductOperationTemplateDependency> orphaned =
                new java.util.ArrayList<>(dependencyRepository.findByOperation_Id(id));
        if (operation.getGroupName() != null && groupMembers(productId, operation.getGroupName()).size() == 1) {
            orphaned.addAll(dependencyRepository.findByProductIdAndTriggerGroupNameIgnoreCase(
                    productId, operation.getGroupName()));
        }
        for (ProductOperationTemplateDependency row : orphaned) {
            ProductOperationTemplate conditional = row.getRequiredOperation();
            conditional.getDependsOn().removeIf(r -> r.getId().equals(row.getId()));
            conditional.setConditional(!conditional.getDependsOn().isEmpty());
            repository.saveAndFlush(conditional);
        }

        if (operation.getGroupName() != null && Boolean.TRUE.equals(operation.getGroupDefault())) {
            // Prvo skini default sa brisane (parcijalni unique), pa promoviši.
            String groupName = operation.getGroupName();
            operation.setGroupDefault(false);
            repository.saveAndFlush(operation);
            promoteDefault(productId, groupName, id);
        }

        repository.delete(operation);
        repository.flush();
    }

    private ProductOperationTemplate load(Long id) {
        return repository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Šablonska operacija nije pronađena: " + id));
    }

    private Product requireProduct(Long productId) {
        return productRepository.findById(productId)
                .orElseThrow(() -> new EntityNotFoundException("Proizvod nije pronađen: " + productId));
    }

    private WorkCodeCategory resolveWorkCodeCategory(Long id) {
        if (id == null) {
            return null;
        }
        return workCodeCategoryRepository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Kategorija radnog koda nije pronađena: " + id));
    }

    private void requireNameFree(Long productId, String opName, Long excludeId) {
        if (opName != null && repository.opNameTakenByAnother(productId, opName, excludeId)) {
            throw new ConflictException("Šablon sa tim nazivom već postoji u šablonima ovog proizvoda.");
        }
    }

    private static String blankToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
