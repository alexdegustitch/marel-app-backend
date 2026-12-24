package com.aleksandarparipovic.marel_app.product;

import com.aleksandarparipovic.marel_app.auth.CurrentUserService;
import com.aleksandarparipovic.marel_app.common.ConflictException;
import com.aleksandarparipovic.marel_app.display_name.DisplayNameEntityType;
import com.aleksandarparipovic.marel_app.display_name.DisplayNameService;
import com.aleksandarparipovic.marel_app.product.dto.ProductDeletePreview;
import com.aleksandarparipovic.marel_app.product.repository.ProductRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityNotFoundException;
import jakarta.persistence.PersistenceException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

/**
 * Deleting a product outright — for one entered by mistake, never for one that
 * was used.
 *
 * <p><b>The rule.</b> A product may be deleted ONLY when neither it nor any of
 * its operations (archived ones included) is named anywhere work, orders or
 * times were recorded: production orders, sample orders, manufacturing times
 * and their requests, kartoni/shifts (work logs and their report facts),
 * monthly scrap and razrade. Every one of those is
 * counted below — archived and cancelled rows count too, because they are
 * still history somebody may have to read.
 *
 * <p><b>Two locks on the same door.</b> The counts are the readable refusal.
 * The schema is the hard one: every table that records USE references
 * {@code products} / {@code operations} with RESTRICT or NO ACTION, so even a
 * work log entered between the check and the delete makes the database refuse
 * the statement and the whole transaction rolls back. Nothing used can be
 * deleted, not even by a race.
 *
 * <p><b>What goes with it</b> — rows that only DESCRIBE the product and mean
 * nothing without it: its operations (with their norm versions, activations,
 * variant bindings, dependencies, automatic-entry rules and field history),
 * operation groups,
 * variants (with their values and images), the attributes they are built
 * from, substitute codes, custom spec lines, attribute values, images and per-role display names. The audit log
 * keeps every deleted row: each of those tables has an audit trigger that
 * fires on DELETE with the old row and the actor. Archive events are kept as
 * they are for deleted operations and employees.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ProductDeletionService {

    /** The product's own operations, archived included. */
    private static final String OPS = "(SELECT o.id FROM operations o WHERE o.product_id = :id)";

    private final ProductRepository productRepository;
    private final EntityManager entityManager;
    private final DisplayNameService displayNameService;
    private final CurrentUserService currentUserService;

    // ── Reading before deciding ──────────────────────────────────────────────

    /** Where this product is used, counted; empty blockers means it may be deleted. */
    @Transactional(readOnly = true)
    public ProductDeletePreview preview(Long id) {
        Product product = require(id);
        List<String> blockers = new ArrayList<>();

        // ── The product itself ──
        long productionOrders = count("""
                SELECT count(DISTINCT production_order_id) FROM production_order_line_items
                WHERE product_id = :id""", id);
        if (productionOrders > 0) {
            blockers.add("Proizvod je na proizvodnim nalozima (%d %s)."
                    .formatted(productionOrders, naloga(productionOrders)));
        }

        long sampleOrders = count("""
                SELECT count(DISTINCT sample_order_id) FROM sample_order_line_items
                WHERE product_id = :id""", id);
        if (sampleOrders > 0) {
            blockers.add("Proizvod je na nalozima za uzorke (%d %s)."
                    .formatted(sampleOrders, naloga(sampleOrders)));
        }

        long times = count("SELECT count(*) FROM product_manufacturing_times WHERE product_id = :id", id);
        if (times > 0) {
            blockers.add("Proizvod ima unet vreme izrade (%d %s)."
                    .formatted(times, zapisa(times)));
        }

        long timeRequests = count(
                "SELECT count(*) FROM manufacturing_time_requests WHERE product_id = :id", id);
        if (timeRequests > 0) {
            blockers.add("Za proizvod postoje zahtevi za vreme izrade (%d %s)."
                    .formatted(timeRequests, zahteva(timeRequests)));
        }

        // ── Its operations ──
        long workLogs = count("SELECT count(*) FROM work_logs WHERE operation_id IN " + OPS, id);
        if (workLogs > 0) {
            blockers.add("Operacije proizvoda su unete na kartone / u smene (%d %s)."
                    .formatted(workLogs, unosa(workLogs)));
        }

        // Report projection of work_logs; keyed on the product too, and it holds
        // its own FKs, so a stray row is reported here rather than as a constraint.
        long facts = count("""
                SELECT count(*) FROM work_log_facts
                WHERE product_id = :id OR operation_id IN """ + OPS, id);
        if (facts > 0 && workLogs == 0) {
            blockers.add("Proizvod ima izvedene podatke za izveštaje (%d %s)."
                    .formatted(facts, unosa(facts)));
        }

        long scraps = count("""
                SELECT count(*) FROM monthly_scraps
                WHERE product_id = :id OR operation_id IN """ + OPS, id);
        if (scraps > 0) {
            blockers.add("Proizvod ima unet mesečni škart (%d %s)."
                    .formatted(scraps, zapisa(scraps)));
        }

        // Only when the product's own times did not already say it: a time of
        // some other product naming one of these operations is still a use.
        long timeOps = count("""
                SELECT count(*) FROM product_manufacturing_time_operations
                WHERE operation_id IN """ + OPS, id);
        if (timeOps > 0 && times == 0) {
            blockers.add("Operacije proizvoda se koriste u vremenu izrade (%d %s)."
                    .formatted(timeOps, stavki(timeOps)));
        }

        long scope = count("""
                SELECT count(*) FROM production_order_scope_request_operations
                WHERE operation_id IN """ + OPS, id);
        if (scope > 0) {
            blockers.add("Operacije proizvoda su u razradi naloga (%d %s)."
                    .formatted(scope, stavki(scope)));
        }

        // ── What would go with it ──
        long operations = count("SELECT count(*) FROM operations WHERE product_id = :id", id);
        long normVersions = count(
                "SELECT count(*) FROM operation_norm_versions WHERE operation_id IN " + OPS, id);
        long operationTemplates = count(
                "SELECT count(*) FROM product_operation_templates WHERE product_id = :id", id);
        long variants = count("SELECT count(*) FROM product_variants WHERE product_id = :id", id);
        long variantAttributes = count("SELECT count(*) FROM variant_attributes WHERE product_id = :id", id);
        long substitutes = count("SELECT count(*) FROM product_substitutes WHERE product_id = :id", id);
        long images = count("""
                SELECT count(*) FROM images
                WHERE product_id = :id
                   OR product_variant_id IN (SELECT v.id FROM product_variants v WHERE v.product_id = :id)
                """, id);
        long customerFavourites = count(
                "SELECT count(*) FROM customer_frequent_variants WHERE product_id = :id", id);

        return new ProductDeletePreview(blockers.isEmpty(), List.copyOf(blockers),
                operations, operationTemplates, normVersions, variants, variantAttributes, substitutes, images,
                customerFavourites);
    }

    // ── Deleting ─────────────────────────────────────────────────────────────

    /**
     * Delete one product nothing ever used, with everything that only describes it.
     *
     * <p>The guard is re-run here rather than trusted from the dialog: a karton
     * or a nalog could have named the product after the preview was read.
     */
    @Transactional
    @CacheEvict(value = "product-options", allEntries = true)
    public void delete(Long id) {
        Product product = require(id);

        // Serialises two deletes / an archive of the same product; the FKs
        // below are what make a concurrent USE impossible to lose.
        entityManager.createNativeQuery("SELECT id FROM products WHERE id = :id FOR UPDATE")
                .setParameter("id", id)
                .getResultList();

        ProductDeletePreview preview = preview(id);
        if (!preview.deletable()) {
            throw new ConflictException(
                    "Proizvod se ne može obrisati jer je korišćen: "
                            + String.join(" ", preview.blockers())
                            + " Arhivirajte ga — svi unosi ostaju zabeleženi.");
        }

        String name = product.getProductName();
        @SuppressWarnings("unchecked")
        List<Number> rawOpIds = entityManager
                .createNativeQuery("SELECT id FROM operations WHERE product_id = :id")
                .setParameter("id", id)
                .getResultList();
        List<Long> operationIds = rawOpIds.stream().map(Number::longValue).toList();

        try {
            // Field history of rows that are about to stop existing (FK RESTRICT).
            exec("DELETE FROM operations_history WHERE operation_id IN " + OPS, id);
            // Automatic-entry rules are settings of the operations, not work.
            exec("DELETE FROM employee_auto_operations WHERE operation_id IN " + OPS, id);
            // Both directions stay inside the product (composite FK), so all of
            // them go; the required-side FK would otherwise refuse the delete.
            exec("DELETE FROM operation_dependencies WHERE product_id = :id", id);
            // Norm versions, activations and variant bindings CASCADE from here.
            exec("DELETE FROM operations WHERE product_id = :id", id);
            exec("DELETE FROM operation_groups WHERE product_id = :id", id);
            exec("DELETE FROM product_substitutes WHERE product_id = :id", id);
            exec("DELETE FROM product_custom_attributes WHERE product_id = :id", id);
            // Variant values and variant images CASCADE.
            exec("DELETE FROM product_variants WHERE product_id = :id", id);
            // Conditions first: the conditional side of a pair does not cascade.
            exec("DELETE FROM product_operation_template_dependencies WHERE product_id = :id", id);
            exec("DELETE FROM product_operation_templates WHERE product_id = :id", id);
            // A retired type's template may still name an attribute; values CASCADE.
            exec("""
                    DELETE FROM product_type_operation_binding_attributes WHERE variant_attribute_id IN
                        (SELECT a.id FROM variant_attributes a WHERE a.product_id = :id)""", id);
            exec("DELETE FROM variant_attributes WHERE product_id = :id", id);
            // Product images and attribute values CASCADE.
            exec("DELETE FROM products WHERE id = :id", id);
        } catch (PersistenceException | DataIntegrityViolationException e) {
            // A use slipped in after the check: the schema refused, nothing is
            // deleted (the transaction rolls back on this exception).
            log.warn("Product {} delete refused by the database: {}", id, e.getMessage());
            throw new ConflictException(
                    "Proizvod se ne može obrisati jer je upravo negde korišćen. Osvežite stranicu.");
        }

        // No FK does this — the id is polymorphic.
        displayNameService.removeAllForEntities(DisplayNameEntityType.OPERATION, operationIds);
        displayNameService.removeAllForEntities(DisplayNameEntityType.PRODUCT, List.of(id));

        // The managed instance points at a row that no longer exists.
        entityManager.detach(product);

        log.info("Product {} (\"{}\") deleted with {} operation(s) by user {}",
                id, name, operationIds.size(), currentUserService.getCurrentUserId());
    }

    // ── Helpers ──────────────────────────────────────────────────────────────

    private Product require(Long id) {
        return productRepository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Proizvod ne postoji: " + id));
    }

    private void exec(String sql, Long id) {
        entityManager.createNativeQuery(sql).setParameter("id", id).executeUpdate();
    }

    private long count(String sql, Long id) {
        Number result = (Number) entityManager.createNativeQuery(sql)
                .setParameter("id", id)
                .getSingleResult();
        return result == null ? 0L : result.longValue();
    }

    private static String naloga(long n) {
        return pluralSr(n, "nalog", "naloga", "naloga");
    }

    private static String zapisa(long n) {
        return pluralSr(n, "zapis", "zapisa", "zapisa");
    }

    private static String zahteva(long n) {
        return pluralSr(n, "zahtev", "zahteva", "zahteva");
    }

    private static String unosa(long n) {
        return pluralSr(n, "unos", "unosa", "unosa");
    }

    private static String stavki(long n) {
        return pluralSr(n, "stavka", "stavke", "stavki");
    }

    /** 1 / 2-4 / 5+ — the three Serbian forms, by the last two digits. */
    private static String pluralSr(long n, String one, String few, String many) {
        long tens = Math.abs(n) % 100;
        long units = Math.abs(n) % 10;
        if (tens >= 11 && tens <= 14) {
            return many;
        }
        if (units == 1) {
            return one;
        }
        if (units >= 2 && units <= 4) {
            return few;
        }
        return many;
    }
}
