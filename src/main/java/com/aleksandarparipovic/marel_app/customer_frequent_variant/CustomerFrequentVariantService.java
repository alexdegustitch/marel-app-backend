package com.aleksandarparipovic.marel_app.customer_frequent_variant;

import com.aleksandarparipovic.marel_app.common.ConflictException;
import com.aleksandarparipovic.marel_app.customer.Customer;
import com.aleksandarparipovic.marel_app.customer.CustomerRepository;
import com.aleksandarparipovic.marel_app.customer_frequent_variant.dto.CustomerFrequentVariantDtos.CreateRequest;
import com.aleksandarparipovic.marel_app.customer_frequent_variant.dto.CustomerFrequentVariantDtos.Row;
import com.aleksandarparipovic.marel_app.customer_frequent_variant.dto.CustomerFrequentVariantDtos.UpdateRequest;
import com.aleksandarparipovic.marel_app.display_name.DisplayNameService;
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
 */
@Service
@RequiredArgsConstructor
public class CustomerFrequentVariantService {

    private final CustomerFrequentVariantRepository repository;
    private final CustomerRepository customerRepository;
    private final ProductVariantRepository productVariantRepository;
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
        Customer customer = requireCustomer(customerId);

        ProductVariant variant = productVariantRepository.findById(request.productVariantId())
                .orElseThrow(() -> new EntityNotFoundException(
                        "Varijanta nije pronađena: " + request.productVariantId()));

        if (variant.getProduct() == null
                || !variant.getProduct().getId().equals(request.productId())) {
            throw new ConflictException("Izabrana varijanta ne pripada izabranom proizvodu.");
        }
        if (variant.getArchivedAt() != null) {
            throw new ConflictException("Arhivirana varijanta ne može da se označi kao česta.");
        }
        if (repository.existsByCustomerIdAndProductVariantId(customerId, variant.getId())) {
            throw new ConflictException("Ta varijanta je već označena kao česta za ovog kupca.");
        }

        CustomerFrequentVariant saved = repository.save(CustomerFrequentVariant.builder()
                .customer(customer)
                .product(variant.getProduct())
                .productVariant(variant)
                .note(blankToNull(request.note()))
                .build());
        return toRow(saved);
    }

    @Transactional
    public Row updateNote(Long customerId, Long id, UpdateRequest request) {
        CustomerFrequentVariant row = load(customerId, id);
        row.setNote(blankToNull(request.note()));
        return toRow(repository.save(row));
    }

    @Transactional
    public void delete(Long customerId, Long id) {
        repository.delete(load(customerId, id));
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
        return new Row(
                row.getId(),
                row.getProduct().getId(),
                displayNameService.productName(
                        row.getProduct().getId(), row.getProduct().getProductName()),
                row.getProduct().getProductCode(),
                row.getProductVariant().getId(),
                row.getProductVariant().displayLabel(),
                row.getProductVariant().attributesLabel(),
                row.getNote(),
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
