package com.aleksandarparipovic.marel_app.product_substitute;

import com.aleksandarparipovic.marel_app.common.ConflictException;
import com.aleksandarparipovic.marel_app.product.Product;
import com.aleksandarparipovic.marel_app.product.ProductDeletionService;
import com.aleksandarparipovic.marel_app.product.dto.ProductDeletePreview;
import com.aleksandarparipovic.marel_app.product.repository.ProductRepository;
import com.aleksandarparipovic.marel_app.product_substitute.dto.ProductSubstituteDtos.ProductSubstituteCreateRequest;
import com.aleksandarparipovic.marel_app.product_substitute.dto.ProductSubstituteDtos.ProductSubstituteDto;
import com.aleksandarparipovic.marel_app.product_substitute.dto.ProductSubstituteDtos.ProductToSubstituteRequest;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

/**
 * A row that was entered as a product of its own, but is another product under
 * a second code and catalogue number, becomes that product's substitute.
 *
 * <p>The row itself is deleted under exactly the rules of
 * {@link ProductDeletionService}: once an order, a karton or a manufacturing
 * time names it, it is history and stays a product. Substitutes it already had
 * are the same product under yet another code, so they move to the target
 * instead of going with it. All of it is one transaction: either the number
 * ends up under the target, or nothing has changed.
 */
@Service
@RequiredArgsConstructor
public class ProductToSubstituteService {

    private final ProductRepository products;
    private final ProductSubstituteRepository substitutes;
    private final ProductSubstituteService substituteService;
    private final ProductDeletionService deletionService;

    @Transactional
    @CacheEvict(value = "product-options", allEntries = true)
    public ProductSubstituteDto convert(Long productId, ProductToSubstituteRequest request) {
        Product source = require(productId);
        if (productId.equals(request.getTargetProductId())) {
            throw new IllegalArgumentException("Proizvod ne može da bude zamenski samom sebi.");
        }
        Product target = require(request.getTargetProductId());
        if (target.isArchived()) {
            throw new ConflictException("Proizvod „" + target.getProductName()
                    + "“ je arhiviran. Prvo ga vratite iz arhive.");
        }

        ProductDeletePreview preview = deletionService.preview(source.getId());
        if (!preview.deletable()) {
            throw new ConflictException("Proizvod ne može da postane zamenski jer je korišćen: "
                    + String.join(" ", preview.blockers()));
        }

        moveSubstitutes(source, target);
        // First the row goes, then its number is free to be written again.
        deletionService.delete(source.getId());

        ProductSubstituteCreateRequest substitute = new ProductSubstituteCreateRequest();
        substitute.setName(request.getName());
        substitute.setCode(request.getCode());
        substitute.setCatalogNumber(request.getCatalogNumber());
        substitute.setValidFrom(LocalDate.now());
        substitute.setNote(request.getNote());
        return substituteService.create(target.getId(), substitute);
    }

    private void moveSubstitutes(Product source, Product target) {
        List<ProductSubstitute> own = substitutes.findByProduct_IdOrderByIdAsc(source.getId());
        for (ProductSubstitute substitute : own) {
            // The code is unique within a product, and the two may both use it.
            if (!substitute.isArchived() && substitute.getCode() != null
                    && substitutes.codeTakenInProduct(target.getId(), substitute.getCode(), null)) {
                throw new ConflictException("Oba proizvoda imaju zamenski sa kodom „" + substitute.getCode()
                        + "“. Izmenite ili arhivirajte jedan od njih pa pokušajte ponovo.");
            }
            substitute.setProduct(target);
            // Archived along with the old row; restoring the target must not wake it.
            substitute.setArchivedByProduct(false);
        }
        substitutes.saveAllAndFlush(own);
    }

    private Product require(Long productId) {
        return products.findById(productId)
                .orElseThrow(() -> new EntityNotFoundException("Proizvod nije pronađen: " + productId));
    }
}
