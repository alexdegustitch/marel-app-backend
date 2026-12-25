package com.aleksandarparipovic.marel_app.operation;

import com.aleksandarparipovic.marel_app.operation.OperationPlacement.Placed;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** "Radi se posle / pre": which step the new operation takes and who moves for it. */
class OperationPlacementTest {

    private static final Placed CAST = new Placed(1L, "Livenje", 1, false);
    private static final Placed PRESS_A = new Placed(2L, "Presa A", 2, false);
    private static final Placed PRESS_B = new Placed(3L, "Presa B", 2, false);
    private static final Placed ASSEMBLE = new Placed(4L, "Montaža", 3, false);
    private static final Placed PACK = new Placed(5L, "Pakovanje", 6, false);
    private static final Placed LOOSE = new Placed(6L, "Brušenje", null, false);
    private static final List<Placed> ALL = List.of(CAST, PRESS_A, PRESS_B, ASSEMBLE, PACK, LOOSE);

    @Test
    @DisplayName("after: a step of its own right behind; a gap absorbs the move")
    void after() {
        OperationPlacement placement = OperationPlacement.between(ALL, CAST, null);
        assertThat(placement.step()).isEqualTo(2);
        assertThat(placement.moved()).isEqualTo(Map.of(2L, 3, 3L, 3, 4L, 4));
    }

    @Test
    @DisplayName("before: takes its step, and it moves down together with whoever shares it")
    void before() {
        OperationPlacement placement = OperationPlacement.between(ALL, null, PRESS_B);
        assertThat(placement.step()).isEqualTo(2);
        assertThat(placement.moved()).isEqualTo(Map.of(2L, 3, 3L, 3, 4L, 4));
    }

    @Test
    @DisplayName("after the last one nobody moves")
    void afterTheLast() {
        OperationPlacement placement = OperationPlacement.between(ALL, PACK, null);
        assertThat(placement.step()).isEqualTo(7);
        assertThat(placement.moved()).isEmpty();
    }

    @Test
    @DisplayName("between two: right behind the first, still before the second")
    void between() {
        OperationPlacement adjacent = OperationPlacement.between(ALL, PRESS_A, ASSEMBLE);
        assertThat(adjacent.step()).isEqualTo(3);
        assertThat(adjacent.moved()).isEqualTo(Map.of(4L, 4));

        OperationPlacement apart = OperationPlacement.between(ALL, ASSEMBLE, PACK);
        assertThat(apart.step()).isEqualTo(4);
        assertThat(apart.moved()).isEmpty();
    }

    @Test
    @DisplayName("a product without any order starts it with the named ones")
    void noOrderYet() {
        Placed a = new Placed(1L, "Livenje", null, false);
        Placed b = new Placed(2L, "Montaža", null, false);
        List<Placed> product = List.of(a, b, LOOSE);
        assertThat(OperationPlacement.between(product, a, null)).isEqualTo(new OperationPlacement(2, Map.of(1L, 1)));
        assertThat(OperationPlacement.between(product, null, b)).isEqualTo(new OperationPlacement(1, Map.of(2L, 2)));
        assertThat(OperationPlacement.between(product, a, b)).isEqualTo(new OperationPlacement(2, Map.of(1L, 1, 2L, 3)));
    }

    @Test
    @DisplayName("a step only an archived operation still holds does not count as an order")
    void archivedSetsNoOrder() {
        Placed old = new Placed(9L, "Staro", 4, true);
        Placed a = new Placed(1L, "Livenje", null, false);
        assertThat(OperationPlacement.between(List.of(old, a), a, null))
                .isEqualTo(new OperationPlacement(2, Map.of(1L, 1)));
    }

    @Test
    @DisplayName("refuses what has no answer, and says why")
    void refuses() {
        assertThatThrownBy(() -> OperationPlacement.between(ALL, ASSEMBLE, CAST)).hasMessageContaining("se radi posle");
        assertThatThrownBy(() -> OperationPlacement.between(ALL, PRESS_A, PRESS_B)).hasMessageContaining("istom koraku");
        assertThatThrownBy(() -> OperationPlacement.between(ALL, LOOSE, null)).hasMessageContaining("još nema korak");
        assertThatThrownBy(() -> OperationPlacement.between(ALL, CAST, CAST)).hasMessageContaining("Ista operacija");
    }
}
