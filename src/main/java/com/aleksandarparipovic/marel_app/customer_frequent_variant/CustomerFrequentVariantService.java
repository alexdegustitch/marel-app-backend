package com.aleksandarparipovic.marel_app.customer_frequent_variant;

import com.aleksandarparipovic.marel_app.common.ConflictException;
import com.aleksandarparipovic.marel_app.customer.Customer;
import com.aleksandarparipovic.marel_app.customer.CustomerRepository;
import com.aleksandarparipovic.marel_app.customer_frequent_variant.dto.CustomerFrequentVariantDtos.CreateRequest;
import com.aleksandarparipovic.marel_app.customer_frequent_variant.dto.CustomerFrequentVariantDtos.Row;
import com.aleksandarparipovic.marel_app.customer_frequent_variant.dto.CustomerFrequentVariantDtos.UpdateRequest;
import com.aleksandarparipovic.marel_app.display_name.DisplayNameService;
import com.aleksandarparipovic.marel_app.product.Product;
import com.aleksandarparipovic.marel_app.product.repository.ProductRepository;
import com.aleksandarparipovic.marel_app.product_variant.ProductVariant;
import com.aleksandarparipovic.marel_app.product_variant.ProductVariantRepository;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * The variants a customer is known to ask for, kept so the order form can
 * offer them the moment the product is picked.
 *
 * <p>Preferences, not history — creating, rewording and deleting them touches
 * no order (the audit trigger still records who did what). The one structural
 * rule is held twice: the variant must belong to the named product, checked
 * here so the refusal is a sentence, and by the composite FK so a race cannot
 * slip past the sentence.
 *
 * <p>V105: the variant is optional (a note-only habit must carry its note, one
 * per product), and exactly one row per product is PRIMARY while the product
 * has any — the first one becomes primary by itself, and deleting the primary
 * hands it to the oldest remaining row.
 */
@Service
@RequiredArgsConstructor
public class CustomerFrequentVariantService {

    private final CustomerFrequentVariantRepository repository;
    private final CustomerRepository customerRepository;
    private final ProductVariantRepository productVariantRepository;
    private final ProductRepository productRepository;
    private final DisplayNameService displayNameService;

    @Transactional(readOnly = true)
    public List<Row> list(Long customerId) {
        requireCustomer(customerId);
        return repository.findByCustomerIdOrderByProductIdAscIdAsc(customerId)
                .stream()
                .map(this::toRow)
                .toList();
    }

    @Transactional
    public Row create(Long customerId, CreateRequest request) {
        /*
         * The first habit of a product is primary on its own — otherwise the
         * form would have nothing to fill in until someone thought of a star.
         * Cleared FIRST: clearPrimary empties the persistence context, so
         * nothing loaded below may come before it. A refusal further down
         * rolls the clearing back with everything else.
         */
        boolean hasPrimary = repository.existsByCustomerIdAndProductIdAndPrimaryTrue(customerId, request.productId());
        boolean primary = !hasPrimary || Boolean.TRUE.equals(request.primary());
        if (primary && hasPrimary) {
            repository.clearPrimary(customerId, request.productId());
        }

        Customer customer = requireCustomer(customerId);
        String note = blankToNull(request.note());

        Product product = productRepository.findById(request.productId())
                .orElseThrow(() -> new EntityNotFoundException(
                        "Proizvod nije pronađen: " + request.productId()));
        if (product.isVirtual()) {
            throw new ConflictException("Interni proizvod se ne poručuje, pa ne može biti uobičajen za kupca.");
        }

        ProductVariant variant = null;
        if (request.productVariantId() != null) {
            variant = productVariantRepository.findById(request.productVariantId())
                    .orElseThrow(() -> new EntityNotFoundException(
                            "Varijanta nije pronađena: " + request.productVariantId()));
            if (variant.getProduct() == null || !variant.getProduct().getId().equals(product.getId())) {
                throw new ConflictException("Izabrana varijanta ne pripada izabranom proizvodu.");
            }
            if (variant.getArchivedAt() != null) {
                throw new ConflictException("Arhivirana varijanta ne može da se označi kao česta.");
            }
            if (repository.existsByCustomerIdAndProductVariantId(customerId, variant.getId())) {
                throw new ConflictException("Ta varijanta je već zapamćena za ovog kupca.");
            }
        } else {
            if (note == null) {
                throw new ConflictException("Bez varijante, upišite napomenu — inače nema šta da se popuni.");
            }
            if (repository.existsByCustomerIdAndProductIdAndProductVariantIsNull(customerId, product.getId())) {
                throw new ConflictException(
                        "Za ovaj proizvod već postoji napomena bez varijante — izmenite nju.");
            }
        }

        CustomerFrequentVariant saved = repository.save(CustomerFrequentVariant.builder()
                .customer(customer)
                .product(product)
                .productVariant(variant)
                .note(note)
                .primary(primary)
                .build());
        return toRow(saved);
    }

    @Transactional
    public Row updateNote(Long customerId, Long id, UpdateRequest request) {
        CustomerFrequentVariant row = load(customerId, id);
        String note = blankToNull(request.note());
        if (note == null && row.getProductVariant() == null) {
            throw new ConflictException(
                    "Napomena bez varijante ne može da ostane prazna — uklonite je ako više ne važi.");
        }
        row.setNote(note);
        return toRow(repository.save(row));
    }

    @Transactional
    public Row makePrimary(Long customerId, Long id) {
        CustomerFrequentVariant row = load(customerId, id);
        if (row.isPrimary()) {
            return toRow(row);
        }
        Long productId = row.getProduct().getId();
        repository.clearPrimary(customerId, productId);
        // clearPrimary cleared the persistence context — read the row again.
        CustomerFrequentVariant fresh = load(customerId, id);
        fresh.setPrimary(true);
        return toRow(repository.saveAndFlush(fresh));
    }

    /**
     * Removing the primary row hands "primary" to the product's oldest
     * remaining row, so the form keeps filling in while any habit is left.
     */
    @Transactional
    public void delete(Long customerId, Long id) {
        CustomerFrequentVariant row = load(customerId, id);
        boolean wasPrimary = row.isPrimary();
        Long productId = row.getProduct().getId();
        repository.delete(row);
        repository.flush();
        if (wasPrimary) {
            repository.findByCustomerIdAndProductIdOrderByIdAsc(customerId, productId)
                    .stream()
                    .findFirst()
                    .ifPresent(next -> {
                        next.setPrimary(true);
                        repository.save(next);
                    });
        }
    }

    /** Scoped load — an id under the wrong customer's address is "not found", not someone else's row. */
    private CustomerFrequentVariant load(Long customerId, Long id) {
        CustomerFrequentVariant row = repository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Česta varijanta nije pronađena: " + id));
        if (!row.getCustomer().getId().equals(customerId)) {
            throw new EntityNotFoundException("Česta varijanta nije pronađena: " + id);
        }
        return row;
    }

    private Row toRow(CustomerFrequentVariant row) {
        ProductVariant variant = row.getProductVariant();
        return new Row(
                row.getId(),
                row.getProduct().getId(),
                displayNameService.productName(
                        row.getProduct().getId(), row.getProduct().getProductName()),
                row.getProduct().getProductCode(),
                variant == null ? null : variant.getId(),
                variant == null ? null : variant.displayLabel(),
                variant == null ? null : variant.attributesLabel(),
                row.getNote(),
                row.isPrimary(),
                row.getCreatedAt());
    }

    private Customer requireCustomer(Long customerId) {
        return customerRepository.findById(customerId)
                .orElseThrow(() -> new EntityNotFoundException("Kupac nije pronađen: " + customerId));
    }

    private static String blankToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
