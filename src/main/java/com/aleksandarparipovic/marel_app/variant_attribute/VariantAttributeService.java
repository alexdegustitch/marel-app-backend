package com.aleksandarparipovic.marel_app.variant_attribute;

import com.aleksandarparipovic.marel_app.common.ConflictException;
import com.aleksandarparipovic.marel_app.product_type.ProductType;
import com.aleksandarparipovic.marel_app.product_type.ProductTypeRepository;
import com.aleksandarparipovic.marel_app.variant_attribute.dto.VariantAttributeDtos.*;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * The šifarnik of variant attributes and their options, per product type.
 *
 * <p><b>Archiving, never deleting.</b> A value that a variant or an operation
 * binding references must keep meaning what it meant; archiving only takes it
 * off the forms. The rule the whole design leans on (SPEC odluka 15): an
 * archived option is not offered for NEW variants or bindings, the existing
 * ones stay valid.
 *
 * <p><b>Deleting, only when nothing uses it.</b> An attribute added by mistake
 * (wrong type, typo, a test) that no operation binding and no product variant
 * ever picked would otherwise stay as litter on the type forever. Deleting it
 * is allowed exactly then — see {@link #deletePreview}. The database agrees:
 * {@code operation_variant_options} and {@code product_variant_values}
 * reference its options without a cascade, so a used attribute cannot be
 * deleted even if the guard were skipped. Its options are
 * {@code ON DELETE CASCADE} and go with it; the audit triggers on both tables
 * keep the deleted rows and the actor.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class VariantAttributeService {

    private final VariantAttributeRepository attributes;
    private final VariantAttributeOptionRepository options;
    private final ProductTypeRepository types;
    private final EntityManager entityManager;
    private final com.aleksandarparipovic.marel_app.operation.OperationNameSync operationNameSync;
    /** Codes shown beside operation names: a renamed attribute or a changed code/value drops them. */
    private final com.aleksandarparipovic.marel_app.operation.OperationValueCodes operationValueCodes;
    private final com.aleksandarparipovic.marel_app.product_type_operation.ProductTypeOperationRepository typeTemplates;

    // ── attributes ───────────────────────────────────────────────────────────

    /** The whole schema of a type, options nested — one call feeds the admin drawer. */
    @Transactional(readOnly = true)
    public List<VariantAttributeDto> listForType(Long productTypeId) {
        requireType(productTypeId);
        List<VariantAttribute> list = attributes.findByProductType_IdOrderBySortOrderAscNameAsc(productTypeId);
        if (list.isEmpty()) {
            return List.of();
        }
        Map<Long, List<VariantAttributeOption>> byAttribute = options
                .findByAttribute_IdInOrderBySortOrderAscValueAsc(list.stream().map(VariantAttribute::getId).toList())
                .stream()
                .collect(Collectors.groupingBy(o -> o.getAttribute().getId()));
        return list.stream()
                .map(a -> toDto(a, byAttribute.getOrDefault(a.getId(), List.of())))
                .toList();
    }

    @Transactional
    public VariantAttributeDto create(Long productTypeId, VariantAttributeCreateRequest request) {
        ProductType type = requireType(productTypeId);
        String name = request.getName().trim();
        if (attributes.nameTakenInTypeByAnother(productTypeId, name, null)) {
            throw new ConflictException("Varijantni atribut sa tim nazivom već postoji na ovom tipu.");
        }
        VariantAttribute attribute = VariantAttribute.builder()
                .productType(type)
                .name(name)
                .required(request.getRequired() == null || request.getRequired())
                .sortOrder(request.getSortOrder() != null ? request.getSortOrder() : 0)
                .build();
        return toDto(attributes.save(attribute), List.of());
    }

    @Transactional
    public VariantAttributeDto update(Long id, VariantAttributeUpdateRequest request) {
        VariantAttribute attribute = loadAttribute(id);
        if (request.getName() != null) {
            String name = request.getName().trim();
            if (name.isEmpty()) {
                throw new IllegalArgumentException("Naziv varijantnog atributa je obavezan.");
            }
            if (attributes.nameTakenInTypeByAnother(attribute.getProductType().getId(), name, id)) {
                throw new ConflictException("Varijantni atribut sa tim nazivom već postoji na ovom tipu.");
            }
            String oldName = attribute.getName();
            attribute.setName(name);
            if (!oldName.equals(name)) {
                renamePlaceholders(attribute, oldName, name);
            }
        }
        if (request.getRequired() != null) {
            attribute.setRequired(request.getRequired());
        }
        if (request.getSortOrder() != null) {
            attribute.setSortOrder(request.getSortOrder());
        }
        VariantAttribute saved = attributes.save(attribute);
        // The attribute name orders the codes beside operation names.
        operationValueCodes.invalidate();
        return toDto(saved, options.findByAttribute_IdOrderBySortOrderAscValueAsc(id));
    }

    @Transactional
    public void archive(Long id) {
        VariantAttribute attribute = loadAttribute(id);
        attribute.archive();
        attributes.save(attribute);
    }

    @Transactional
    public void restore(Long id) {
        VariantAttribute attribute = loadAttribute(id);
        attribute.restore();
        attributes.save(attribute);
    }

    // ── deleting an unused attribute ─────────────────────────────────────────

    /**
     * Why this attribute cannot be deleted, counted rather than guessed.
     *
     * <p>Three things can reference an attribute: an operation's binding, a
     * product variant (both through its values), and — since V90 — a product
     * type's operation template, which names the attribute itself (no value).
     * Kartoni and orders never name
     * an attribute themselves — they reach it only THROUGH one of those two
     * (a karton line through a bound operation, an order line through a
     * variant) — so their counts are reported as the consequence of the first
     * two, never on their own.
     */
    @Transactional(readOnly = true)
    public VariantAttributeDeletePreview deletePreview(Long id) {
        loadAttribute(id);
        List<String> blockers = new ArrayList<>();

        long operations = count("""
                SELECT count(DISTINCT operation_id) FROM operation_variant_options
                WHERE variant_attribute_id = :id
                """, id);
        if (operations > 0) {
            @SuppressWarnings("unchecked")
            List<String> names = entityManager.createNativeQuery("""
                    SELECT DISTINCT o.op_name FROM operation_variant_options ovo
                    JOIN operations o ON o.id = ovo.operation_id
                    WHERE ovo.variant_attribute_id = :id
                    ORDER BY o.op_name
                    LIMIT 3
                    """)
                    .setParameter("id", id)
                    .getResultList();
            String sample = String.join(", ", names) + (operations > names.size() ? ", …" : "");
            blockers.add("Na vrednosti atributa vezane su operacije (%d): %s.".formatted(operations, sample));

            long workLogs = count("""
                    SELECT count(*) FROM work_logs
                    WHERE operation_id IN (SELECT operation_id FROM operation_variant_options
                                           WHERE variant_attribute_id = :id)
                    """, id);
            if (workLogs > 0) {
                blockers.add("Te operacije su unete u smene kartona (%d %s).".formatted(workLogs, unosa(workLogs)));
            }
        }

        // V90 — šablon tipa je treći korisnik: red u binding tabeli šablona
        // znači da bi brisanje atributa promenilo šta se nudi pri kopiranju.
        long templateOperations = count("""
                SELECT count(DISTINCT product_type_operation_id)
                FROM product_type_operation_binding_attributes
                WHERE variant_attribute_id = :id
                """, id);
        if (templateOperations > 0) {
            blockers.add("Atribut određuje operacije u šablonu tipa (%d).".formatted(templateOperations));
        }

        long variants = count("""
                SELECT count(DISTINCT product_variant_id) FROM product_variant_values
                WHERE variant_attribute_id = :id
                """, id);
        if (variants > 0) {
            blockers.add("Atribut koriste varijante proizvoda (%d).".formatted(variants));

            String usedVariants = "(SELECT product_variant_id FROM product_variant_values WHERE variant_attribute_id = :id)";
            long orderLines = count("SELECT count(*) FROM production_order_line_items WHERE product_variant_id IN "
                    + usedVariants, id)
                    + count("SELECT count(*) FROM sample_order_line_items WHERE product_variant_id IN "
                    + usedVariants, id);
            if (orderLines > 0) {
                blockers.add("Te varijante su na nalozima (%d %s).".formatted(orderLines, stavki(orderLines)));
            }
            long times = count("SELECT count(*) FROM product_manufacturing_times WHERE product_variant_id IN "
                    + usedVariants, id);
            if (times > 0) {
                blockers.add("Te varijante imaju vreme izrade (%d).".formatted(times));
            }
        }

        long optionCount = count("SELECT count(*) FROM variant_attribute_options WHERE variant_attribute_id = :id", id);
        return new VariantAttributeDeletePreview(blockers.isEmpty(), blockers, optionCount);
    }

    /**
     * Delete an attribute nothing ever used, with its values.
     *
     * <p>The guard is re-run here rather than trusted from the dialog: a
     * binding or a variant could have been made in between.
     */
    @Transactional
    public void delete(Long id) {
        VariantAttribute attribute = loadAttribute(id);
        VariantAttributeDeletePreview preview = deletePreview(id);
        if (!preview.deletable()) {
            throw new ConflictException(
                    "Atribut se ne može obrisati jer je korišćen: "
                            + String.join(" ", preview.blockers())
                            + " Arhivirajte ga — postojeće varijante i operacije ostaju važeće.");
        }
        String name = attribute.getName();
        // Options are ON DELETE CASCADE in the schema, but they are deleted
        // through JPA first: an option already managed in this persistence
        // context would otherwise still point at the removed attribute and
        // fail the flush.
        options.deleteAll(options.findByAttribute_IdOrderBySortOrderAscValueAsc(id));
        options.flush();
        attributes.delete(attribute);
        attributes.flush();
        log.info("Variant attribute {} (\"{}\") deleted", id, name);
    }

    private long count(String sql, Long id) {
        return ((Number) entityManager.createNativeQuery(sql)
                .setParameter("id", id)
                .getSingleResult()).longValue();
    }

    private static String unosa(long n) {
        return n % 10 == 1 && n % 100 != 11 ? "unos" : "unosa";
    }

    private static String stavki(long n) {
        long mod10 = n % 10;
        long mod100 = n % 100;
        if (mod10 == 1 && mod100 != 11) return "stavka";
        if (mod10 >= 2 && mod10 <= 4 && (mod100 < 12 || mod100 > 14)) return "stavke";
        return "stavki";
    }

    // ── options ──────────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<VariantAttributeOptionDto> listOptions(Long attributeId) {
        loadAttribute(attributeId);
        return options.findByAttribute_IdOrderBySortOrderAscValueAsc(attributeId)
                .stream().map(this::toDto).toList();
    }

    @Transactional
    public VariantAttributeOptionDto createOption(Long attributeId, VariantAttributeOptionCreateRequest request) {
        VariantAttribute attribute = loadAttribute(attributeId);
        if (attribute.isArchived()) {
            throw new ConflictException("Arhiviranom varijantnom atributu se ne dodaju opcije.");
        }
        String value = request.getValue().trim();
        if (options.valueTakenInAttributeByAnother(attributeId, value, null)) {
            throw new ConflictException("Opcija sa tom vrednošću već postoji na ovom atributu.");
        }
        VariantAttributeOption option = VariantAttributeOption.builder()
                .attribute(attribute)
                .value(value)
                .code(normalizedCode(request.getCode()))
                .sortOrder(request.getSortOrder() != null ? request.getSortOrder() : 0)
                .build();
        return toDto(options.save(option));
    }

    /**
     * V92 — placeholders name the attribute ("{Navrtka}"), so a rename carries
     * them along: in the type's template operations and in the templates of
     * operations already on products. No operation name changes — the value,
     * not the attribute's name, fills a placeholder.
     */
    private void renamePlaceholders(VariantAttribute attribute, String oldName, String newName) {
        for (var template : typeTemplates.findByProductType_IdOrderBySortOrderAscOpNameAsc(
                attribute.getProductType().getId())) {
            String renamed = com.aleksandarparipovic.marel_app.operation.OperationNameTemplate
                    .renamePlaceholder(template.getOpName(), oldName, newName);
            if (!renamed.equals(template.getOpName())) {
                template.setOpName(renamed);
            }
        }
        operationNameSync.afterAttributeRenamed(attribute.getId(), oldName, newName);
    }

    /**
     * Value text, code and order. V92: when the text a name shows changes (the
     * code, or the value of a value without a code), every operation whose name
     * is built from a template bound to this value gets the new name — or, if a
     * new name would collide on its product, the whole change is refused.
     */
    @Transactional
    public VariantAttributeOptionDto updateOption(Long id, VariantAttributeOptionUpdateRequest request) {
        VariantAttributeOption option = loadOption(id);
        String labelBefore = com.aleksandarparipovic.marel_app.operation.OperationNameTemplate.labelOf(option);
        if (request.getValue() != null) {
            String value = request.getValue().trim();
            if (value.isEmpty()) {
                throw new IllegalArgumentException("Vrednost opcije je obavezna.");
            }
            if (options.valueTakenInAttributeByAnother(option.getAttribute().getId(), value, id)) {
                throw new ConflictException("Opcija sa tom vrednošću već postoji na ovom atributu.");
            }
            option.setValue(value);
        }
        // V91 — null = leave the code as is; an empty string takes it off.
        if (request.getCode() != null) {
            option.setCode(normalizedCode(request.getCode()));
        }
        if (request.getSortOrder() != null) {
            option.setSortOrder(request.getSortOrder());
        }
        VariantAttributeOption saved = options.save(option);
        operationValueCodes.invalidate();
        int renamed = 0;
        if (!labelBefore.equals(com.aleksandarparipovic.marel_app.operation.OperationNameTemplate.labelOf(saved))) {
            renamed = operationNameSync.afterOptionChanged(saved.getId());
        }
        return toDto(saved, renamed);
    }

    /** Off the forms; every variant and binding that picked it stays valid. */
    @Transactional
    public void archiveOption(Long id) {
        VariantAttributeOption option = loadOption(id);
        option.archive();
        options.save(option);
    }

    @Transactional
    public void restoreOption(Long id) {
        VariantAttributeOption option = loadOption(id);
        // A live twin with the same value would trip uq_vao_attr_value_ci;
        // said here in words instead of as a constraint violation.
        if (option.isArchived() && options.valueTakenInAttributeByAnother(
                option.getAttribute().getId(), option.getValue(), id)) {
            throw new ConflictException("Aktivna vrednost „" + option.getValue()
                    + "\" već postoji na ovom atributu — arhiviranu nije moguće vratiti.");
        }
        option.restore();
        options.save(option);
    }

    /**
     * Why this one value cannot be deleted. Same two references as for the
     * whole attribute (an operation binding, a product variant); kartoni and
     * orders reach a value only through them.
     */
    @Transactional(readOnly = true)
    public VariantAttributeOptionDeletePreview optionDeletePreview(Long id) {
        loadOption(id);
        List<String> blockers = new ArrayList<>();

        long operations = count("""
                SELECT count(DISTINCT operation_id) FROM operation_variant_options
                WHERE variant_attribute_option_id = :id
                """, id);
        if (operations > 0) {
            @SuppressWarnings("unchecked")
            List<String> names = entityManager.createNativeQuery("""
                    SELECT DISTINCT o.op_name FROM operation_variant_options ovo
                    JOIN operations o ON o.id = ovo.operation_id
                    WHERE ovo.variant_attribute_option_id = :id
                    ORDER BY o.op_name
                    LIMIT 3
                    """)
                    .setParameter("id", id)
                    .getResultList();
            String sample = String.join(", ", names) + (operations > names.size() ? ", …" : "");
            blockers.add("Na vrednost su vezane operacije (%d): %s.".formatted(operations, sample));

            long workLogs = count("""
                    SELECT count(*) FROM work_logs
                    WHERE operation_id IN (SELECT operation_id FROM operation_variant_options
                                           WHERE variant_attribute_option_id = :id)
                    """, id);
            if (workLogs > 0) {
                blockers.add("Te operacije su unete u smene kartona (%d %s).".formatted(workLogs, unosa(workLogs)));
            }
        }

        long variants = count("""
                SELECT count(DISTINCT product_variant_id) FROM product_variant_values
                WHERE variant_attribute_option_id = :id
                """, id);
        if (variants > 0) {
            blockers.add("Vrednost koriste varijante proizvoda (%d).".formatted(variants));

            String usedVariants = "(SELECT product_variant_id FROM product_variant_values WHERE variant_attribute_option_id = :id)";
            long orderLines = count("SELECT count(*) FROM production_order_line_items WHERE product_variant_id IN "
                    + usedVariants, id)
                    + count("SELECT count(*) FROM sample_order_line_items WHERE product_variant_id IN "
                    + usedVariants, id);
            if (orderLines > 0) {
                blockers.add("Te varijante su na nalozima (%d %s).".formatted(orderLines, stavki(orderLines)));
            }
        }
        return new VariantAttributeOptionDeletePreview(blockers.isEmpty(), blockers);
    }

    /** Delete a value nothing ever used — the typo, not the retired value (that one is archived). */
    @Transactional
    public void deleteOption(Long id) {
        VariantAttributeOption option = loadOption(id);
        VariantAttributeOptionDeletePreview preview = optionDeletePreview(id);
        if (!preview.deletable()) {
            throw new ConflictException(
                    "Vrednost se ne može obrisati jer je korišćena: "
                            + String.join(" ", preview.blockers())
                            + " Arhivirajte je — postojeće varijante i operacije ostaju važeće.");
        }
        String value = option.getValue();
        options.delete(option);
        options.flush();
        operationValueCodes.invalidate();
        log.info("Variant attribute option {} (\"{}\") deleted", id, value);
    }

    // ── plumbing ─────────────────────────────────────────────────────────────

    private VariantAttribute loadAttribute(Long id) {
        return attributes.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Varijantni atribut nije pronađen: " + id));
    }

    private VariantAttributeOption loadOption(Long id) {
        return options.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Opcija varijantnog atributa nije pronađena: " + id));
    }

    private ProductType requireType(Long productTypeId) {
        return types.findById(productTypeId)
                .orElseThrow(() -> new EntityNotFoundException("Tip proizvoda nije pronađen: " + productTypeId));
    }

    private VariantAttributeDto toDto(VariantAttribute attribute, List<VariantAttributeOption> attributeOptions) {
        return VariantAttributeDto.builder()
                .id(attribute.getId())
                .productTypeId(attribute.getProductType().getId())
                .name(attribute.getName())
                .required(attribute.getRequired())
                .sortOrder(attribute.getSortOrder())
                .active(attribute.getIsActive())
                .archived(attribute.isArchived())
                .options(attributeOptions.stream().map(this::toDto).toList())
                .build();
    }

    /** V91 — trimmed; an empty code is no code at all. */
    private static String normalizedCode(String code) {
        if (code == null) return null;
        String trimmed = code.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private VariantAttributeOptionDto toDto(VariantAttributeOption option) {
        return toDto(option, null);
    }

    private VariantAttributeOptionDto toDto(VariantAttributeOption option, Integer renamedOperations) {
        return VariantAttributeOptionDto.builder()
                .id(option.getId())
                .variantAttributeId(option.getAttribute().getId())
                .value(option.getValue())
                .code(option.getCode())
                .sortOrder(option.getSortOrder())
                .active(option.getIsActive())
                .archived(option.isArchived())
                .renamedOperations(renamedOperations)
                .build();
    }
}
