package com.aleksandarparipovic.marel_app.product_substitute;

import com.aleksandarparipovic.marel_app.common.ConflictException;
import com.aleksandarparipovic.marel_app.product.Product;
import com.aleksandarparipovic.marel_app.product.repository.ProductRepository;
import com.aleksandarparipovic.marel_app.product_substitute.dto.ProductSubstituteDtos.*;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Substitute products (V88): the other codes a product answers to. The rules
 * the database cannot hold are held here: a substitute carries at least one
 * identifier (code or catalogue number), and a code or catalogue number names
 * exactly one live thing GLOBALLY — products and substitutes together, in both
 * directions (ProductService holds the mirror half).
 *
 * <p>No hard delete: lines that ordered under a code keep pointing at it, so a
 * substitute is archived, never erased. Archiving is allowed even while in use
 * — it only stops NEW lines.
 */
@Service
@RequiredArgsConstructor
public class ProductSubstituteService {

    private final ProductSubstituteRepository substitutes;
    private final ProductRepository products;
    private final com.aleksandarparipovic.marel_app.product.ProductIdentifierGuard identifierGuard;

    @Transactional(readOnly = true)
    public List<ProductSubstituteDto> listForProduct(Long productId, boolean onlyActive) {
        requireProduct(productId);
        List<ProductSubstitute> list = onlyActive
                ? substitutes.findByProduct_IdAndArchivedAtIsNullAndIsActiveTrueOrderByIdAsc(productId)
                : substitutes.findByProduct_IdOrderByIdAsc(productId);
        return list.stream().map(s -> toDto(s, substitutes.isReferenced(s.getId()))).toList();
    }

    @Transactional
    @CacheEvict(value = "product-options", allEntries = true)
    public ProductSubstituteDto create(Long productId, ProductSubstituteCreateRequest request) {
        Product product = requireProduct(productId);

        String name = request.getName().trim();
        String code = blankToNull(request.getCode());
        String catalogNumber = blankToNull(request.getCatalogNumber());
        requireIdentifier(code, catalogNumber);
        requireOrderedWindow(request.getValidFrom(), request.getValidTo());
        requireCodeFree(code, null);
        requireCatalogNumberFree(catalogNumber, null);

        ProductSubstitute substitute = ProductSubstitute.builder()
                .product(product)
                .name(name)
                .code(code)
                .catalogNumber(catalogNumber)
                .isActive(request.getActive() == null || request.getActive())
                .validFrom(request.getValidFrom())
                .validTo(request.getValidTo())
                .note(blankToNull(request.getNote()))
                .build();
        ProductSubstitute saved = substitutes.save(substitute);
        return toDto(saved, false);
    }

    @Transactional
    @CacheEvict(value = "product-options", allEntries = true)
    public ProductSubstituteDto update(Long id, ProductSubstituteUpdateRequest request) {
        ProductSubstitute substitute = load(id);

        if (request.getName() != null) {
            String name = request.getName().trim();
            if (name.isEmpty()) {
                throw new IllegalArgumentException("Naziv zamenskog proizvoda je obavezan.");
            }
            substitute.setName(name);
        }
        if (request.getCode() != null) {
            String code = blankToNull(request.getCode());
            if (code != null) {
                requireCodeFree(code, id);
            }
            substitute.setCode(code);
        }
        if (request.getCatalogNumber() != null) {
            String catalogNumber = blankToNull(request.getCatalogNumber());
            if (catalogNumber != null) {
                requireCatalogNumberFree(catalogNumber, id);
            }
            substitute.setCatalogNumber(catalogNumber);
        }
        requireIdentifier(substitute.getCode(), substitute.getCatalogNumber());

        if (request.getActive() != null) {
            substitute.setIsActive(request.getActive());
        }
        if (request.getValidFrom() != null) {
            substitute.setValidFrom(request.getValidFrom());
        } else if (Boolean.TRUE.equals(request.getClearValidFrom())) {
            substitute.setValidFrom(null);
        }
        if (request.getValidTo() != null) {
            substitute.setValidTo(request.getValidTo());
        } else if (Boolean.TRUE.equals(request.getClearValidTo())) {
            substitute.setValidTo(null);
        }
        requireOrderedWindow(substitute.getValidFrom(), substitute.getValidTo());

        if (request.getNote() != null) {
            substitute.setNote(blankToNull(request.getNote()));
        }

        return toDto(substitutes.save(substitute), substitutes.isReferenced(id));
    }

    /** Off the pickers; order lines that hold it keep holding it. */
    @Transactional
    @CacheEvict(value = "product-options", allEntries = true)
    public void archive(Long id) {
        ProductSubstitute substitute = load(id);
        substitute.archive();
        substitutes.save(substitute);
    }

    @Transactional
    @CacheEvict(value = "product-options", allEntries = true)
    public void restore(Long id) {
        ProductSubstitute substitute = load(id);
        if (substitute.getProduct().isArchived()) {
            throw new ConflictException("Proizvod je arhiviran — prvo vratite proizvod.");
        }
        // The code may have moved on while this row was archived.
        requireCodeFree(substitute.getCode(), id);
        requireCatalogNumberFree(substitute.getCatalogNumber(), id);
        substitute.restore();
        substitutes.save(substitute);
    }

    // ── the global-uniqueness sentences ──────────────────────────────────────

    private void requireCodeFree(String code, Long excludeSubstituteId) {
        if (code == null) {
            return;
        }
        if (substitutes.codeTakenByAnother(code, excludeSubstituteId)) {
            throw new ConflictException("Zamenski proizvod sa kodom „" + code + "“ već postoji.");
        }
        // Any product, archived included — no index spans the two tables.
        identifierGuard.productCodeConflict(code, null).ifPresent(message -> {
            throw new ConflictException(message);
        });
    }

    private void requireCatalogNumberFree(String catalogNumber, Long excludeSubstituteId) {
        if (catalogNumber == null) {
            return;
        }
        if (substitutes.catalogNumberTakenByAnother(catalogNumber, excludeSubstituteId)) {
            throw new ConflictException(
                    "Zamenski proizvod sa kataloškim brojem „" + catalogNumber + "“ već postoji.");
        }
        identifierGuard.catalogNumberConflict(catalogNumber, null).ifPresent(message -> {
            throw new ConflictException(message);
        });
    }

    private static void requireIdentifier(String code, String catalogNumber) {
        if (code == null && catalogNumber == null) {
            throw new IllegalArgumentException("Zamenski proizvod mora imati kod ili kataloški broj.");
        }
    }

    private static void requireOrderedWindow(java.time.LocalDate from, java.time.LocalDate to) {
        if (from != null && to != null && to.isBefore(from)) {
            throw new IllegalArgumentException("Datum „važi do“ ne može biti pre datuma „važi od“.");
        }
    }

    // ── plumbing ─────────────────────────────────────────────────────────────

    private ProductSubstitute load(Long id) {
        return substitutes.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Zamenski proizvod nije pronađen: " + id));
    }

    private Product requireProduct(Long productId) {
        return products.findById(productId)
                .orElseThrow(() -> new EntityNotFoundException("Proizvod nije pronađen: " + productId));
    }

    private static String blankToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    static ProductSubstituteDto toDto(ProductSubstitute s, boolean inUse) {
        return ProductSubstituteDto.builder()
                .id(s.getId())
                .productId(s.getProduct().getId())
                .name(s.getName())
                .code(s.getCode())
                .catalogNumber(s.getCatalogNumber())
                .active(s.getIsActive())
                .validFrom(s.getValidFrom())
                .validTo(s.getValidTo())
                .note(s.getNote())
                .archived(s.isArchived())
                .inUse(inUse)
                .build();
    }
}
