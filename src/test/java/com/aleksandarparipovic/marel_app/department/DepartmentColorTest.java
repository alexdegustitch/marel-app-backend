package com.aleksandarparipovic.marel_app.department;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DepartmentColorTest {

    @Test
    void blankMeansNoColour() {
        assertThat(DepartmentService.normalizeColor(null)).isNull();
        assertThat(DepartmentService.normalizeColor("")).isNull();
        assertThat(DepartmentService.normalizeColor("  ")).isNull();
    }

    @Test
    void knownFamilyIsTrimmedAndLowerCased() {
        assertThat(DepartmentService.normalizeColor(" Teal ")).isEqualTo("teal");
        assertThat(DepartmentService.normalizeColor("grape")).isEqualTo("grape");
    }

    @Test
    void theAddedFamiliesAreAccepted() {
        for (String color : new String[] {"sky", "navy", "brown", "maroon", "olive", "sand"}) {
            assertThat(DepartmentService.normalizeColor(color)).isEqualTo(color);
        }
        assertThat(DepartmentService.ALLOWED_COLORS).hasSize(20);
    }

    @Test
    void unknownFamilyIsRejected() {
        assertThatThrownBy(() -> DepartmentService.normalizeColor("#ff0000"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Nepoznata boja sektora");
    }
}
