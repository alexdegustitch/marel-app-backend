package com.aleksandarparipovic.marel_app.operation;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The pure rule behind „Livenje (GEO)": the codes of the bound values go into
 * parentheses after the name — except the ones the name already carries.
 */
class OperationValueCodesTest {

    @Test
    @DisplayName("codes go after the name in parentheses, comma-separated")
    void appendsCodes() {
        assertThat(OperationValueCodes.decorate("Livenje", List.of("GEO"))).isEqualTo("Livenje (GEO)");
        assertThat(OperationValueCodes.decorate("Montaža ", List.of("GEO", "CRV")))
                .isEqualTo("Montaža (GEO, CRV)");
    }

    @Test
    @DisplayName("a code the name already carries (from a template, by hand) is not repeated")
    void skipsCodesInTheName() {
        assertThat(OperationValueCodes.decorate("Livenje PAL GEO", List.of("GEO"))).isEqualTo("Livenje PAL GEO");
        assertThat(OperationValueCodes.decorate("Livenje PAL geo", List.of("GEO"))).isEqualTo("Livenje PAL geo");
        assertThat(OperationValueCodes.decorate("Montaža PA šraf", List.of("PA", "CRV")))
                .isEqualTo("Montaža PA šraf (CRV)");
    }

    @Test
    @DisplayName("a name that already got the suffix (a snapshot) never gets it twice")
    void neverTwice() {
        assertThat(OperationValueCodes.decorate("Livenje (GEO)", List.of("GEO"))).isEqualTo("Livenje (GEO)");
    }

    @Test
    @DisplayName("only whole words count — a code inside another word is still added")
    void wholeWordsOnly() {
        assertThat(OperationValueCodes.decorate("Geometrija", List.of("GEO"))).isEqualTo("Geometrija (GEO)");
        assertThat(OperationValueCodes.decorate("Sečenje Cu", List.of("Cu"))).isEqualTo("Sečenje Cu");
    }

    @Test
    @DisplayName("a value without a code shows by its value, spaces included")
    void valuesWithSpaces() {
        assertThat(OperationValueCodes.decorate("Livenje", List.of("Z duga"))).isEqualTo("Livenje (Z duga)");
        assertThat(OperationValueCodes.decorate("Livenje Z duga", List.of("Z duga"))).isEqualTo("Livenje Z duga");
    }
}
