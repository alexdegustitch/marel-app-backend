package com.aleksandarparipovic.marel_app.product_substitute;

import com.aleksandarparipovic.marel_app.common.ConflictException;
import com.aleksandarparipovic.marel_app.product.Product;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDate;

/**
 * The one sentence every order line with a substitute shares: the substitute is
 * OPTIONAL (NULL = the main product itself), but a named one must belong to the
 * line's product, be live, be switched on, and be inside its validity window
 * TODAY — the day the line is written. Lines already holding one are never
 * re-checked: the gates stop new lines only.
 */
@Component
@RequiredArgsConstructor
public class ProductSubstituteLineResolver {

    private final ProductSubstituteRepository substitutes;

    public ProductSubstitute resolveForLine(Product product, Long productSubstituteId) {
        if (productSubstituteId == null) {
            return null;
        }
        ProductSubstitute substitute = substitutes.findById(productSubstituteId)
                .orElseThrow(() -> new EntityNotFoundException(
                        "Zamenski proizvod nije pronađen: " + productSubstituteId));
        if (!substitute.getProduct().getId().equals(product.getId())) {
            throw new ConflictException("Zamenski proizvod ne pripada proizvodu „"
                    + product.getProductName() + "“.");
        }
        if (substitute.isArchived()) {
            throw new ConflictException("Zamenski proizvod „" + substitute.getName()
                    + "“ je arhiviran i ne ulazi u nove stavke.");
        }
        if (!Boolean.TRUE.equals(substitute.getIsActive())) {
            throw new ConflictException("Zamenski proizvod „" + substitute.getName()
                    + "“ je isključen i ne ulazi u nove stavke.");
        }
        if (!substitute.validOn(LocalDate.now())) {
            throw new ConflictException("Zamenski proizvod „" + substitute.getName()
                    + "“ nije u periodu važenja i ne ulazi u nove stavke.");
        }
        return substitute;
    }
}
