package com.aleksandarparipovic.marel_app.product_type;

import com.aleksandarparipovic.marel_app.auth.CurrentUserService;
import com.aleksandarparipovic.marel_app.common.ConflictException;
import com.aleksandarparipovic.marel_app.product.Product;
import com.aleksandarparipovic.marel_app.product.ProductDeletionService;
import com.aleksandarparipovic.marel_app.product.dto.ProductDeletePreview;
import com.aleksandarparipovic.marel_app.product.repository.ProductRepository;
import com.aleksandarparipovic.marel_app.product_type.dto.ProductTypeDeletePreview;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityNotFoundException;
import jakarta.persistence.PersistenceException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

/**
 * Deleting a product type outright.
 *
 * <p><b>The rule.</b> A type with no products may be deleted. A type WITH
 * products may be deleted only together with all of them, only when the caller
 * says so explicitly, and only when every single one of them may itself be
 * deleted — the same test {@link ProductDeletionService} applies to one
 * product: on no order, sample, karton, manufacturing time, razrada or scrap.
 * One used product keeps the whole type; nothing is deleted halfway.
 *
 * <p>Archived products count: they are still the type's, and the page that
 * offers the delete does not list them, so the preview says how many there are.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ProductTypeDeletionService {

    private final ProductTypeRepository typeRepository;
    private final ProductRepository productRepository;
    private final ProductDeletionService productDeletionService;
    private final EntityManager entityManager;
    private final CurrentUserService currentUserService;

    @Transactional(readOnly = true)
    public ProductTypeDeletePreview preview(Long id) {
        require(id);
        List<Product> products = productRepository.findByProductType_IdOrderByProductNameAsc(id);

        List<String> blockers = new ArrayList<>();
        for (Product product : products) {
            ProductDeletePreview one = productDeletionService.preview(product.getId());
            if (!one.deletable()) {
                blockers.add("%s: %s".formatted(product.getProductName(), String.join(" ", one.blockers())));
            }
        }

        return new ProductTypeDeletePreview(
                blockers.isEmpty(),
                List.copyOf(blockers),
                products.size(),
                products.stream().filter(Product::isArchived).count(),
                count("SELECT count(*) FROM product_type_operations WHERE product_type_id = :id", id),
                count("SELECT count(*) FROM variant_attributes WHERE product_type_id = :id", id),
                count("SELECT count(*) FROM product_type_attributes WHERE product_type_id = :id", id));
    }

    /**
     * @param withProducts the caller's explicit consent that the type's products
     *                     are deleted too; without it a type that has any is refused
     */
    @Transactional
    public void delete(Long id, boolean withProducts) {
        ProductType type = require(id);
        String name = type.getName();
        // Serialises two deletes; a product filed here meanwhile is refused by its FK.
        entityManager.createNativeQuery("SELECT id FROM product_types WHERE id = :id FOR UPDATE")
                .setParameter("id", id)
                .getResultList();

        // Read again here, not trusted from the dialog.
        ProductTypeDeletePreview preview = preview(id);
        if (!preview.deletable()) {
            throw new ConflictException("Tip se ne može obrisati: " + String.join(" ", preview.blockers())
                    + " Arhivirajte ga — svi unosi ostaju zabeleženi.");
        }
        if (preview.products() > 0 && !withProducts) {
            throw new ConflictException(
                    "Tip ima proizvode (%d). Potvrdite da se i oni trajno brišu.".formatted(preview.products()));
        }

        for (Product product : productRepository.findByProductType_IdOrderByProductNameAsc(id)) {
            productDeletionService.delete(product.getId());
        }

        try {
            // The trigger side of a dependency does not cascade, so all go first.
            exec("DELETE FROM product_type_operation_dependencies WHERE product_type_id = :id", id);
            // Their variant-attribute bindings CASCADE.
            exec("DELETE FROM product_type_operations WHERE product_type_id = :id", id);
            // What a product since moved elsewhere filled in here: V114 carried the
            // values over to the product's own lines, and its attributes are its own.
            exec("""
                    DELETE FROM product_attribute_values WHERE product_type_attribute_id IN
                        (SELECT a.id FROM product_type_attributes a WHERE a.product_type_id = :id)""", id);
            exec("""
                    UPDATE variant_attributes SET product_type_id = NULL
                    WHERE product_type_id = :id AND product_id IS NOT NULL""", id);
            exec("DELETE FROM product_type_attributes WHERE product_type_id = :id", id);
            // Values CASCADE.
            exec("DELETE FROM variant_attributes WHERE product_type_id = :id", id);
            // Images CASCADE.
            exec("DELETE FROM product_types WHERE id = :id", id);
        } catch (PersistenceException | DataIntegrityViolationException e) {
            log.warn("Product type {} delete refused by the database: {}", id, e.getMessage());
            throw new ConflictException(
                    "Tip se ne može obrisati jer je upravo negde korišćen. Osvežite stranicu.");
        }
        entityManager.detach(type);

        log.info("Product type {} (\"{}\") deleted with {} product(s) by user {}",
                id, name, preview.products(), currentUserService.getCurrentUserId());
    }

    private ProductType require(Long id) {
        return typeRepository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Tip proizvoda nije pronađen: " + id));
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
}
