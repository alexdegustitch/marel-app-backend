package com.aleksandarparipovic.marel_app.analytics;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class PerformanceScaleTest {

    @ParameterizedTest(name = "{0} % stands in the step from {1}")
    @DisplayName("a step never straddles 80, 90 or 100")
    @CsvSource({
            "79.99, 78", "80, 80", "81.9, 80",
            "89.99, 88", "90, 90",
            "98, 98", "99.99, 98", "100, 98", "100.01, 100", "102, 100", "102.01, 102",
            // Off the scale: kept at its ends rather than lost.
            "12, 60", "60, 60", "130, 128", "412.5, 128"
    })
    void stepsRespectTheZones(String performance, int from) {
        assertThat(PerformanceScale.stepOf(new BigDecimal(performance))).isEqualTo(from);
    }

    @Test
    @DisplayName("counts everybody, names only the first few")
    void countsAllNamesSome() {
        PerformanceScale scale = new PerformanceScale();
        for (int i = 1; i <= 9; i++) scale.add(new BigDecimal("95"), "Radnik " + i);

        assertThat(scale.toBins()).singleElement().satisfies(bin -> {
            assertThat(bin.from()).isEqualTo(94);
            assertThat(bin.to()).isEqualTo(96);
            assertThat(bin.count()).isEqualTo(9);
            assertThat(bin.names()).hasSize(6).startsWith("Radnik 1");
        });
    }
}
