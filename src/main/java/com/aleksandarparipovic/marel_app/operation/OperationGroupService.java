package com.aleksandarparipovic.marel_app.operation;

import com.aleksandarparipovic.marel_app.common.ConflictException;
import com.aleksandarparipovic.marel_app.display_name.DisplayNameService;
import com.aleksandarparipovic.marel_app.operation.dto.OperationGroupDtos.*;
import com.aleksandarparipovic.marel_app.operation.repository.OperationGroupFormerMemberRepository;
import com.aleksandarparipovic.marel_app.operation.repository.OperationGroupRepository;
import com.aleksandarparipovic.marel_app.operation.repository.OperationRepository;
import com.aleksandarparipovic.marel_app.product.Product;
import com.aleksandarparipovic.marel_app.product.repository.ProductRepository;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Groups of interchangeable operations — the same job on different machines.
 *
 * <p>The invariants that make the group's UNION of quantities meaningful are
 * all here (SPEC odluka 14): members share the product (the composite FK
 * already refuses the rest), the binding set, {@code units_per_product} and
 * {@code sort_order}; exactly one ACTIVE default per active group (a radio:
 * setting one clears the rest); an archived default hands the radio to
 * somebody first. Changing the default never touches historical calculations —
 * manufacturing times and payroll read snapshots.
 */
@Service
@RequiredArgsConstructor
public class OperationGroupService {

    private final OperationGroupRepository groups;
    private final OperationRepository operations;
    private final ProductRepository products;
    private final DisplayNameService displayNames;
    private final OperationGroupFormerMemberRepository formerMembers;
    private final com.aleksandarparipovic.marel_app.operation.repository.OperationDependencyRepository dependencies;

    @Transactional(readOnly = true)
    public List<OperationGroupDto> listForProduct(Long productId) {
        requireProduct(productId);
        return groups.findByProduct_IdOrderByNameAsc(productId).stream()
                .map(this::toDto)
                .toList();
    }

    @Transactional
    public OperationGroupDto create(OperationGroupCreateRequest request) {
        Product product = requireProduct(request.getProductId());
        String name = request.getName().trim();
        if (groups.nameTakenInProductByAnother(product.getId(), name, null)) {
            throw new ConflictException("Grupa sa tim nazivom već postoji na ovom proizvodu.");
        }
        OperationGroup group = OperationGroup.builder()
                .product(product)
                .name(name)
                .note(blankToNull(request.getNote()))
                .build();
        return toDto(groups.save(group));
    }

    @Transactional
    public OperationGroupDto update(Long id, OperationGroupUpdateRequest request) {
        OperationGroup group = load(id);
        if (request.getName() != null) {
            String name = request.getName().trim();
            if (name.isEmpty()) {
                throw new IllegalArgumentException("Naziv grupe je obavezan.");
            }
            if (groups.nameTakenInProductByAnother(group.getProduct().getId(), name, id)) {
                throw new ConflictException("Grupa sa tim nazivom već postoji na ovom proizvodu.");
            }
            group.setName(name);
        }
        if (request.getNote() != null) {
            group.setNote(blankToNull(request.getNote()));
        }
        return toDto(groups.save(group));
    }

    /**
     * Archives the group. Its members keep living — they only stop being one
     * job: each leaves the group (and the radio), and the group remembers
     * who they were (V97) so that {@link #restore} can put them back.
     */
    @Transactional
    public void archive(Long id) {
        OperationGroup group = load(id);
        if (group.isArchived()) {
            return;
        }
        requireNobodyWaitsOn(group, "arhivirati");
        for (Operation member : operations.findByOperationGroup_Id(id)) {
            formerMembers.remember(id, member.getId(), member.isGroupDefault());
            member.setOperationGroup(null);
            member.setGroupDefault(false);
            operations.save(member);
        }
        group.archive();
        groups.save(group);
    }

    /**
     * Brings the group back with its former members (V97), except those that
     * cannot come: one a live group holds now stays there, one archived in the
     * meantime stays out — both are named in the answer. The members that DO
     * come back must still match each other (binding, KP, step, triggers);
     * if they no longer do, nothing changes and the conflict
     * names the operation and the reason.
     */
    @Transactional
    public OperationGroupRestoreResult restore(Long id) {
        OperationGroup group = load(id);
        if (!group.isArchived()) {
            return OperationGroupRestoreResult.builder().group(toDto(group)).leftOut(List.of()).build();
        }
        if (groups.nameTakenInProductByAnother(group.getProduct().getId(), group.getName(), id)) {
            throw new ConflictException("Živa grupa sa tim nazivom već postoji — ova ostaje arhivirana.");
        }

        List<LeftOutMemberDto> leftOut = new ArrayList<>();
        List<Operation> returning = new ArrayList<>();
        Long formerDefaultId = null;
        for (OperationGroupFormerMemberRepository.FormerMember former : formerMembers.findByGroup(id)) {
            Operation operation = operations.findById(former.operationId()).orElse(null);
            if (operation == null) {
                continue; // trajno obrisana — kaskada bi i red odnela, ovo je samo oprez
            }
            String name = displayNames.operationName(operation.getId(), operation.getOpName());
            if (operation.getOperationGroup() != null) {
                leftOut.add(LeftOutMemberDto.builder()
                        .operationId(operation.getId())
                        .operationName(name)
                        .reason("sada je u grupi „" + operation.getOperationGroup().getName() + "“")
                        .build());
                continue;
            }
            if (operation.isArchived()) {
                leftOut.add(LeftOutMemberDto.builder()
                        .operationId(operation.getId())
                        .operationName(name)
                        .reason("operacija je u međuvremenu arhivirana")
                        .build());
                continue;
            }
            if (former.wasDefault()) {
                formerDefaultId = operation.getId();
            }
            returning.add(operation);
        }

        // Profil = bivši default kad se vraća, inače prvi. Sve se proveri PRE
        // ijedne izmene, pa odbijeno vraćanje ne ostavlja ništa za sobom.
        final Long defaultId = formerDefaultId;
        Operation profile = returning.stream()
                .filter(o -> o.getId().equals(defaultId))
                .findFirst()
                .orElse(returning.isEmpty() ? null : returning.getFirst());
        for (Operation operation : returning) {
            String name = displayNames.operationName(operation.getId(), operation.getOpName());
            if (operation != profile) {
                try {
                    requireMatchesProfile(operation, profile);
                } catch (ConflictException e) {
                    throw new ConflictException("Grupa se ne može vratiti: „" + name + "“ se više ne poklapa sa „"
                            + displayNames.operationName(profile.getId(), profile.getOpName()) + "“. "
                            + e.getMessage());
                }
            }
        }

        group.restore();
        groups.save(group);
        for (Operation operation : returning) {
            operation.setOperationGroup(group);
            operation.setGroupDefault(operation == profile);
            operations.save(operation);
        }
        formerMembers.forget(id);
        return OperationGroupRestoreResult.builder().group(toDto(group)).leftOut(leftOut).build();
    }

    /**
     * Deletes the group for good — empty, with one member or with many. The
     * operations stay; they only leave the group. Live or archived alike; an
     * archived group's memory of its members goes with it (ON DELETE CASCADE).
     */
    @Transactional
    public void delete(Long id) {
        OperationGroup group = load(id);
        requireNobodyWaitsOn(group, "obrisati");
        for (Operation member : operations.findByOperationGroup_Id(id)) {
            member.setOperationGroup(null);
            member.setGroupDefault(false);
            operations.save(member);
        }
        // Članovi moraju izaći iz baze pre nego što FK izgubi metu.
        operations.flush();
        groups.delete(group);
        groups.flush();
    }

    /**
     * Adds an operation to the group. The first member sets the profile; every
     * later one must match it — same units_per_product, same sort_order, same
     * binding set — or the union of their quantities would mean nothing.
     * The first member also becomes the default, so an active group is never
     * without one.
     */
    @Transactional
    public OperationGroupDto addMember(Long groupId, Long operationId) {
        OperationGroup group = load(groupId);
        if (group.isArchived()) {
            throw new ConflictException("Arhiviranoj grupi se ne dodaju članovi.");
        }
        Operation operation = loadOperation(operationId);
        if (operation.getProduct() == null) {
            throw new ConflictException("Osnovna operacija ne može u grupu.");
        }
        if (!operation.getProduct().getId().equals(group.getProduct().getId())) {
            throw new ConflictException("Operacija ne pripada proizvodu ove grupe.");
        }
        if (operation.getOperationGroup() != null) {
            if (operation.getOperationGroup().getId().equals(groupId)) {
                return toDto(group);
            }
            throw new ConflictException("Operacija je već u grupi „"
                    + operation.getOperationGroup().getName() + "“.");
        }
        if (operation.isArchived()) {
            throw new ConflictException("Arhivirana operacija ne ulazi u grupu.");
        }
        // Vlasnik 2026-12-10: uslovna SME u grupu — cela grupa je tada uslovna,
        // pa svi članovi nose ISTE okidače (requireMatchesProfile). Različiti
        // okidači bi mešali "da li se radi" sa "na kojoj mašini".

        List<OperationDependency> waitingOnGroup = dependencies.findByOperationGroup_Id(groupId);
        if (!waitingOnGroup.isEmpty() && operation.isConditional()) {
            throw new ConflictException("Od grupe „" + group.getName() + "“ zavisi: " + names(waitingOnGroup)
                    + ". Uslovna operacija ne može u nju — lanci zavisnosti nisu dozvoljeni.");
        }

        List<Operation> members = operations.findByOperationGroup_Id(groupId);
        if (members.isEmpty()) {
            operation.setOperationGroup(group);
            operation.setGroupDefault(true);
        } else {
            Operation profile = members.get(0);
            inheritGroupCondition(operation, profile);
            requireMatchesProfile(operation, profile);
            operation.setOperationGroup(group);
        }
        operations.save(operation);
        dropConditionsCoveredByGroup(operation, waitingOnGroup);
        return toDto(group);
    }

    /**
     * Takes an operation out. Vlasnik 2026-12-10: the default MAY leave — the
     * radio passes to the next live member in the group's order (by id, as
     * {@link #toDto} lists them), wrapping to the first; so the group never
     * stands without a default while it has a live member.
     */
    @Transactional
    public OperationGroupDto removeMember(Long groupId, Long operationId) {
        OperationGroup group = load(groupId);
        Operation operation = loadOperation(operationId);
        if (operation.getOperationGroup() == null
                || !operation.getOperationGroup().getId().equals(groupId)) {
            return toDto(group);
        }
        boolean lastLive = operations.findByOperationGroup_Id(groupId).stream()
                .noneMatch(m -> !m.getId().equals(operationId) && !m.isArchived());
        if (lastLive) {
            List<OperationDependency> waiting = dependencies.findByOperationGroup_Id(groupId);
            if (!waiting.isEmpty()) {
                throw new ConflictException("Ovo je poslednja mašina grupe „" + group.getName()
                        + "“, a od grupe zavisi: " + names(waiting) + ". Prvo skinite uslov.");
            }
        }
        boolean wasDefault = operation.isGroupDefault();
        /*
         * The partial unique index (ux_operations_one_group_default) is not
         * deferrable — the leaving default's flag must be gone from the
         * database before the heir's lands (same two-step as setDefault).
         */
        operation.setOperationGroup(null);
        operation.setGroupDefault(false);
        operations.saveAndFlush(operation);
        if (wasDefault) {
            nextDefaultAfter(operationId, operations.findByOperationGroup_Id(groupId))
                    .ifPresent(heir -> {
                        heir.setGroupDefault(true);
                        operations.saveAndFlush(heir);
                    });
        }
        return toDto(group);
    }

    /** The next live member after {@code leavingId} by id, wrapping to the first. */
    static java.util.Optional<Operation> nextDefaultAfter(Long leavingId, List<Operation> remaining) {
        List<Operation> live = remaining.stream()
                .filter(m -> !m.isArchived())
                .sorted(Comparator.comparing(Operation::getId))
                .toList();
        return live.stream()
                .filter(m -> m.getId() > leavingId)
                .findFirst()
                .or(() -> live.stream().findFirst());
    }

    /** The radio: exactly one active default per group. */
    @Transactional
    public OperationGroupDto setDefault(Long groupId, Long operationId) {
        OperationGroup group = load(groupId);
        List<Operation> members = operations.findByOperationGroup_Id(groupId);
        Operation target = members.stream()
                .filter(m -> m.getId().equals(operationId))
                .findFirst()
                .orElseThrow(() -> new ConflictException("Operacija nije član ove grupe."));
        if (target.isArchived()) {
            throw new ConflictException("Arhivirana operacija ne može biti default grupe.");
        }
        /*
         * The partial unique index (ux_operations_one_group_default) is not
         * deferrable, so the OLD flag must be gone from the database before
         * the new one lands. Left to one flush, Hibernate orders the two
         * UPDATEs by id — and whenever the new default has the smaller id,
         * both rows are briefly true and the index refuses the switch.
         * Same two-step the norm versions already dance.
         */
        for (Operation member : members) {
            if (member.isGroupDefault() && !member.getId().equals(operationId)) {
                member.setGroupDefault(false);
                operations.saveAndFlush(member);
            }
        }
        if (!target.isGroupDefault()) {
            target.setGroupDefault(true);
            operations.saveAndFlush(target);
        }
        return toDto(group);
    }

    // ── invariants ───────────────────────────────────────────────────────────

    /**
     * Vlasnik 2026-12-11 (pravilo A): grupa od koje neka operacija zavisi ne
     * arhivira se i ne briše — uslov bi inače nestao ili se promenio krišom.
     */
    private void requireNobodyWaitsOn(OperationGroup group, String action) {
        List<OperationDependency> waiting = dependencies.findByOperationGroup_Id(group.getId());
        if (!waiting.isEmpty()) {
            throw new ConflictException("Grupa „" + group.getName() + "“ se ne može " + action
                    + ". Od nje zavisi: " + names(waiting) + ". Prvo skinite uslov.");
        }
    }

    /**
     * Uslov uz celu grupu već pokriva svaku njenu mašinu: ko je čekao i na ovu
     * operaciju i na grupu u koju je upravo ušla, dalje čeka samo na grupu.
     */
    private void dropConditionsCoveredByGroup(Operation joined, List<OperationDependency> waitingOnGroup) {
        for (OperationDependency onGroup : waitingOnGroup) {
            Operation conditional = onGroup.getRequiredOperation();
            if (conditional.getDependsOn().removeIf(d -> d.getOperation() != null
                    && d.getOperation().getId().equals(joined.getId()))) {
                operations.save(conditional);
            }
        }
    }

    private String names(List<OperationDependency> waiting) {
        return waiting.stream()
                .map(OperationDependency::getRequiredOperation)
                .map(o -> "„" + displayNames.operationName(o.getId(), o.getOpName()) + "“")
                .distinct()
                .sorted()
                .collect(Collectors.joining(", "));
    }

    private void requireMatchesProfile(Operation candidate, Operation profile) {
        if (!Objects.equals(candidate.getUnitsPerProduct(), profile.getUnitsPerProduct())) {
            throw new ConflictException(
                    "Članovi grupe moraju imati isti broj komada po proizvodu (KP) — unija učinka inače ne znači ništa.");
        }
        if (!Objects.equals(candidate.getSortOrder(), profile.getSortOrder())) {
            throw new ConflictException("Članovi grupe moraju biti isti korak (isti redosled).");
        }
        Set<Long> candidateBinding = bindingOptionIds(candidate);
        Set<Long> profileBinding = bindingOptionIds(profile);
        if (!candidateBinding.equals(profileBinding)) {
            throw new ConflictException(
                    "Članovi grupe moraju imati isti binding (istu vrednost atributa).");
        }
        // Vlasnik 2026-12-10 — uslovna grupa: uslov važi za ceo posao.
        if (!triggerKeys(candidate).equals(triggerKeys(profile))) {
            throw new ConflictException("Članovi grupe moraju imati iste uslove — „"
                    + displayNames.operationName(candidate.getId(), candidate.getOpName()) + "“ ide "
                    + triggersText(candidate) + ", a grupa " + triggersText(profile) + ".");
        }
    }

    /**
     * Vlasnik 2026-12-10 — operacija BEZ uslova koja ulazi u uslovnu grupu
     * nasleđuje uslov grupe (uslov važi za ceo posao). Drugačiji uslov se ne
     * prepisuje — to odbija requireMatchesProfile. Okidač drugima ne može
     * postati uslovan (bez lanaca).
     */
    private void inheritGroupCondition(Operation candidate, Operation profile) {
        if (!candidate.getDependsOn().isEmpty() || profile.getDependsOn().isEmpty()) {
            return;
        }
        if (dependencies.existsByOperation_Id(candidate.getId())) {
            throw new ConflictException("Grupa je uslovna, a „"
                    + displayNames.operationName(candidate.getId(), candidate.getOpName())
                    + "“ je okidač drugoj uslovnoj operaciji — lanci zavisnosti nisu dozvoljeni.");
        }
        for (OperationDependency dependency : profile.getDependsOn()) {
            candidate.getDependsOn().add(OperationDependency.builder()
                    .operation(dependency.getOperation())
                    .operationGroup(dependency.getOperationGroup())
                    .requiredOperation(candidate)
                    .productId(candidate.getProduct().getId())
                    .build());
        }
        candidate.setConditional(true);
    }

    private static Set<String> triggerKeys(Operation operation) {
        return operation.getDependsOn().stream()
                .map(OperationDependency::triggerKey)
                .collect(Collectors.toSet());
    }

    private String triggersText(Operation operation) {
        if (operation.getDependsOn().isEmpty()) {
            return "u svaku rutu (nije uslovna)";
        }
        return "samo uz: " + operation.getDependsOn().stream()
                .map(d -> d.getOperationGroup() != null
                        ? "„" + d.getOperationGroup().getName() + "“ (bilo koja mašina)"
                        : "„" + displayNames.operationName(d.getOperation().getId(), d.getOperation().getOpName()) + "“")
                .sorted()
                .collect(Collectors.joining(", "));
    }

    private static Set<Long> bindingOptionIds(Operation operation) {
        return operation.getVariantBindings().stream()
                .map(b -> b.getOption().getId())
                .collect(Collectors.toSet());
    }

    // ── plumbing ─────────────────────────────────────────────────────────────

    private List<FormerMemberDto> formerMembersOf(Long groupId) {
        return formerMembers.findByGroup(groupId).stream()
                .map(f -> operations.findById(f.operationId())
                        .map(o -> FormerMemberDto.builder()
                                .operationId(o.getId())
                                .operationName(displayNames.operationName(o.getId(), o.getOpName()))
                                .wasDefault(f.wasDefault())
                                .build())
                        .orElse(null))
                .filter(Objects::nonNull)
                .toList();
    }

    private OperationGroup load(Long id) {
        return groups.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Grupa operacija nije pronađena: " + id));
    }

    private Operation loadOperation(Long id) {
        return operations.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Operacija nije pronađena: " + id));
    }

    private Product requireProduct(Long productId) {
        return products.findById(productId)
                .orElseThrow(() -> new EntityNotFoundException("Proizvod nije pronađen: " + productId));
    }

    private OperationGroupDto toDto(OperationGroup group) {
        List<OperationGroupMemberDto> members = operations.findByOperationGroup_Id(group.getId())
                .stream()
                .sorted(Comparator.comparing(Operation::getId))
                .map(m -> OperationGroupMemberDto.builder()
                        .operationId(m.getId())
                        .operationName(displayNames.operationName(m.getId(), m.getOpName()))
                        .minNorm(m.getMinNorm())
                        .maxNorm(m.getMaxNorm())
                        .unitsPerProduct(m.getUnitsPerProduct())
                        .sortOrder(m.getSortOrder())
                        .groupDefault(m.isGroupDefault())
                        .archived(m.isArchived())
                        .build())
                .toList();
        return OperationGroupDto.builder()
                .id(group.getId())
                .productId(group.getProduct().getId())
                .name(group.getName())
                .note(group.getNote())
                .active(group.getIsActive())
                .archived(group.isArchived())
                .members(members)
                .formerMembers(group.isArchived() ? formerMembersOf(group.getId()) : List.of())
                .build();
    }

    private static String blankToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
