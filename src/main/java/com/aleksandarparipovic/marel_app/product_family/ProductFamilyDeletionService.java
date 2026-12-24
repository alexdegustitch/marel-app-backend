package com.aleksandarparipovic.marel_app.product_family;

import com.aleksandarparipovic.marel_app.auth.CurrentUserService;
import com.aleksandarparipovic.marel_app.common.ConflictException;
import com.aleksandarparipovic.marel_app.product.Product;
import com.aleksandarparipovic.marel_app.product.ProductDeletionService;
import com.aleksandarparipovic.marel_app.product.dto.ProductDeletePreview;
import com.aleksandarparipovic.marel_app.product.repository.ProductRepository;
import com.aleksandarparipovic.marel_app.product_family.dto.ProductFamilyDeletePreview;
import com.aleksandarparipovic.marel_app.product_type.ProductType;
import com.aleksandarparipovic.marel_app.product_type.ProductTypeDeletionService;
import com.aleksandarparipovic.marel_app.product_type.ProductTypeRepository;
import com.aleksandarparipovic.marel_app.product_type.dto.ProductTypeDeletePreview;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

/**
 * Deleting a product family outright — the type rule, one level up.
 *
 * <p>An empty family may be deleted. One WITH types or products goes only
 * together with all of them, only on the caller's explicit consent, and only
 * when each could be deleted itself ({@link ProductTypeDeletionService},
 * {@link ProductDeletionService}: no product was ever used). One used product keeps the whole family; nothing is deleted halfway.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ProductFamilyDeletionService {

    private final ProductFamilyRepository familyRepository;
    private final ProductTypeRepository typeRepository;
    private final ProductTypeDeletionService typeDeletionService;
    private final ProductRepository productRepository;
    private final ProductDeletionService productDeletionService;
    private final EntityManager entityManager;
    private final CurrentUserService currentUserService;

    @Transactional(readOnly = true)
    public ProductFamilyDeletePreview preview(Long id) {
        require(id);
        List<String> blockers = new ArrayList<>();
        long products = 0;
        long archivedProducts = 0;
        List<ProductType> types = typeRepository.findByFamily_IdOrderBySortOrderAscNameAsc(id);
        for (ProductType type : types) {
            ProductTypeDeletePreview one = typeDeletionService.preview(type.getId());
            products += one.products();
            archivedProducts += one.archivedProducts();
            for (String blocker : one.blockers()) {
                blockers.add("Tip %s — %s".formatted(type.getName(), blocker));
            }
        }
        for (Product product : directProducts(id)) {
            products++;
            if (product.isArchived()) {
                archivedProducts++;
            }
            ProductDeletePreview one = productDeletionService.preview(product.getId());
            if (!one.deletable()) {
                blockers.add("%s: %s".formatted(product.getProductName(), String.join(" ", one.blockers())));
            }
        }
        return new ProductFamilyDeletePreview(blockers.isEmpty(), List.copyOf(blockers),
                types.size(), products, archivedProducts);
    }

    /**
     * @param withContents the caller's explicit consent that the family's types
     *                     and their products are deleted too
     */
    @Transactional
    public void delete(Long id, boolean withContents) {
        ProductFamily family = require(id);
        String name = family.getName();
        entityManager.createNativeQuery("SELECT id FROM product_families WHERE id = :id FOR UPDATE")
                .setParameter("id", id)
                .getResultList();

        ProductFamilyDeletePreview preview = preview(id);
        if (!preview.deletable()) {
            throw new ConflictException("Porodica se ne može obrisati: " + String.join(" ", preview.blockers())
                    + " Arhivirajte je — svi unosi ostaju zabeleženi.");
        }
        if ((preview.types() > 0 || preview.products() > 0) && !withContents) {
            throw new ConflictException(
                    "Porodica nije prazna (tipova: %d, proizvoda: %d). Potvrdite da se sve to trajno briše."
                            .formatted(preview.types(), preview.products()));
        }

        for (ProductType type : typeRepository.findByFamily_IdOrderBySortOrderAscNameAsc(id)) {
            typeDeletionService.delete(type.getId(), true);
        }
        for (Product product : directProducts(id)) {
            productDeletionService.delete(product.getId());
        }
        // Images CASCADE.
        entityManager.createNativeQuery("DELETE FROM product_families WHERE id = :id")
                .setParameter("id", id)
                .executeUpdate();
        entityManager.detach(family);

        log.info("Product family {} (\"{}\") deleted with {} type(s) and {} product(s) by user {}",
                id, name, preview.types(), preview.products(), currentUserService.getCurrentUserId());
    }

    /** The family's products no type of it accounts for, archived included. */
    private List<Product> directProducts(Long id) {
        return productRepository.findByFamily_IdOrderByProductNameAsc(id).stream()
                .filter(product -> product.getProductType() == null
                        || !product.getProductType().getFamily().getId().equals(id))
                .toList();
    }

    private ProductFamily require(Long id) {
        return familyRepository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Porodica proizvoda nije pronađena: " + id));
    }
}
