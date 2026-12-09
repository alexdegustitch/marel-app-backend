package com.aleksandarparipovic.marel_app.product;

import com.aleksandarparipovic.marel_app.product.repository.ProductRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

/**
 * Whether a product code or catalogue number is already held by a PRODUCT —
 * live or archived — said as a sentence that names the holder.
 *
 * <p>The unique indexes on {@code products} (code, catalogue number) are not
 * partial on {@code archived_at}: an archived product keeps its number, and
 * nobody else may take it. Checking only live products used to let the request
 * through to the index, which answered with a generic "conflicts with an
 * existing record" — true, but it did not say that the holder is archived, nor
 * which product it is. Substitute catalogue numbers live in another table, so
 * no index spans both; for them this check is the only guard against taking
 * an archived product's number. (Substitute CODES are unique only within
 * their own product since V98 and do not go through here.)
 */
@Component
@RequiredArgsConstructor
public class ProductIdentifierGuard {

    private final ProductRepository productRepository;

    /** The sentence to refuse with, or empty when no other product holds the number. */
    public Optional<String> catalogNumberConflict(String catalogNumber, Long excludeProductId) {
        if (catalogNumber == null || catalogNumber.isBlank()) {
            return Optional.empty();
        }
        List<Product> holders = productRepository.findCatalogNumberHolders(catalogNumber.trim(), excludeProductId);
        return holders.stream().findFirst()
                .map(holder -> sentence("Kataloški broj", catalogNumber.trim(), holder, "kataloški broj"));
    }

    /** The sentence to refuse with, or empty when no other product holds the code. */
    public Optional<String> productCodeConflict(String productCode, Long excludeProductId) {
        if (productCode == null || productCode.isBlank()) {
            return Optional.empty();
        }
        List<Product> holders = productRepository.findProductCodeHolders(productCode.trim(), excludeProductId);
        return holders.stream().findFirst()
                .map(holder -> sentence("Kod", productCode.trim(), holder, "kod"));
    }

    private static String sentence(String label, String value, Product holder, String what) {
        if (holder.isArchived()) {
            return "%s „%s“ već ima arhivirani proizvod „%s“. Vratite taj proizvod iz arhive, "
                    .formatted(label, value, holder.getProductName())
                    + "ili mu posle vraćanja izmenite %s.".formatted(what);
        }
        return "%s „%s“ već ima proizvod „%s“ — %s mora biti jedinstven."
                .formatted(label, value, holder.getProductName(), what);
    }
}
