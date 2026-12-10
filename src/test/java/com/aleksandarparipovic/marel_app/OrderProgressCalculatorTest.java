package com.aleksandarparipovic.marel_app;

import com.aleksandarparipovic.marel_app.production_order_progress.OrderProgressCalculator;
import com.aleksandarparipovic.marel_app.production_order_progress.dto.OperationOutputRow;
import com.aleksandarparipovic.marel_app.production_order_progress.dto.OperationProgress;
import com.aleksandarparipovic.marel_app.production_order_progress.dto.OperationRef;
import com.aleksandarparipovic.marel_app.production_order_progress.dto.OrderProgress;
import com.aleksandarparipovic.marel_app.production_order_progress.dto.ProductProgress;
import com.aleksandarparipovic.marel_app.production_order_progress.dto.ScopeRequirementRow;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The two figures an order carries, and the rules behind them.
 *
 * <p>Every rule here was decided by the owner, and the first two tests are their
 * own worked examples, kept verbatim so a later change that quietly redefines
 * "done" fails against the sentence it was agreed in.
 */
class OrderProgressCalculatorTest {

    private static final Long ORDER = 7L;
    private static final Long PRODUCT = 42L;
    private static final Long LINE = 100L;

    // ── The owner's two examples ────────────────────────────────────────────

    @Test
    @DisplayName("a product is finished as many times as its slowest operation allows")
    void wholeProductsFollowTheSlowestOperation() {
        // "operacije x1, x2, x3 imaju 1, 1, 2 u sklopu, urađeno je 2, 4, 6,
        //  treba nam 10 ovakvih proizvoda" → 2 cela proizvoda, 20 %.
        OrderProgress progress = calculate(
                List.of(requirement("x1", 1, 1, 10),
                        requirement("x2", 2, 1, 10),
                        requirement("x3", 3, 2, 10)),
                List.of(output(1, 2), output(2, 4), output(3, 6)));

        ProductProgress product = progress.products().get(0);
        assertThat(product.wholeProductsDone()).isEqualTo(2);
        assertThat(product.requiredProducts()).isEqualTo(10);
        assertThat(product.percent()).isEqualByComparingTo("20.0");
        assertThat(product.bottleneckOperationName()).isEqualTo("x1");
        // The id travels with the name so the screen can link to the operation.
        assertThat(product.bottleneckOperationId()).isEqualTo(1L);
    }

    @Test
    @DisplayName("the order's own figure is the work: (3+5+7) of (10+5+15) is 50 %")
    void orderPercentIsTheWorkNotTheProducts() {
        // Five products; the three operations take 2, 1 and 3 each, so the order
        // asks for 10, 5 and 15 pieces. Done: 3, 5, 7.
        OrderProgress progress = calculate(
                List.of(requirement("x1", 1, 2, 5),
                        requirement("x2", 2, 1, 5),
                        requirement("x3", 3, 3, 5)),
                List.of(output(1, 3), output(2, 5), output(3, 7)));

        assertThat(progress.requiredPieces()).isEqualTo(30);
        assertThat(progress.donePieces()).isEqualTo(15);
        assertThat(progress.percent()).isEqualByComparingTo("50.0");

        // And the other question, which disagrees on purpose: half the work is
        // done, one whole product exists.
        assertThat(progress.products().get(0).wholeProductsDone()).isEqualTo(1);
        assertThat(progress.products().get(0).percent()).isEqualByComparingTo("20.0");
    }

    // ── The rules the owner chose ───────────────────────────────────────────

    @Nested
    @DisplayName("overproducing one operation")
    class Overproduction {

        @Test
        @DisplayName("cannot carry the order past what the others have done")
        void isCappedAtWhatWasAsked() {
            OrderProgress progress = calculate(
                    List.of(requirement("x1", 1, 2, 5),
                            requirement("x2", 2, 1, 5),
                            requirement("x3", 3, 3, 5)),
                    List.of(output(1, 30)));

            // Without the cap this would read 100 % with nothing shippable.
            assertThat(progress.donePieces()).isEqualTo(10);
            assertThat(progress.percent()).isEqualByComparingTo("33.3");
            assertThat(progress.products().get(0).wholeProductsDone()).isZero();
        }

        @Test
        @DisplayName("is still reported, so nobody has to wonder where the pieces went")
        void isReportedAsRecorded() {
            OrderProgress progress = calculate(
                    List.of(requirement("x1", 1, 2, 5)),
                    List.of(output(1, 30)));

            assertThat(progress.recordedPieces()).isEqualTo(30);
            assertThat(progress.donePieces()).isEqualTo(10);
            OperationProgress operation = progress.products().get(0).operations().get(0);
            assertThat(operation.overproduced()).isTrue();
            assertThat(operation.percent()).isEqualByComparingTo("100.0");
        }
    }

    @Test
    @DisplayName("scrap is recorded beside the pieces and does not reduce them")
    void scrapDoesNotReduceProgress() {
        OrderProgress progress = calculate(
                List.of(requirement("x1", 1, 1, 10)),
                List.of(output(1, 6, 4)));

        assertThat(progress.donePieces()).isEqualTo(6);
        assertThat(progress.scrapPieces()).isEqualTo(4);
        assertThat(progress.products().get(0).wholeProductsDone()).isEqualTo(6);
    }

    @Test
    @DisplayName("no agreed scope is not zero progress — it is no answer at all")
    void withoutScopeThePercentIsAbsent() {
        Map<Long, OrderProgress> progress = OrderProgressCalculator.calculate(
                List.of(), List.of(output(1, 500)), Map.of(), Map.of(), Map.of(ORDER, 3), List.of(ORDER));

        OrderProgress order = progress.get(ORDER);
        assertThat(order.scopeDefined()).isFalse();
        assertThat(order.percent()).isNull();
        assertThat(order.linesWithoutScope()).isEqualTo(3);
        assertThat(order.products()).isEmpty();
    }

    @Test
    @DisplayName("work on an operation the scope does not ask for is reported, never counted")
    void workOutsideTheScopeIsReported() {
        OrderProgress progress = OrderProgressCalculator.calculate(
                List.of(requirement("x1", 1, 1, 10)),
                List.of(output(1, 4), output(99, 250)),
                Map.of(),
                Map.of(99L, new OperationRef(99L, "Nešto drugo", 8L, "Drugi proizvod")),
                Map.of(),
                List.of(ORDER)).get(ORDER);

        assertThat(progress.donePieces()).isEqualTo(4);
        assertThat(progress.percent()).isEqualByComparingTo("40.0");
        assertThat(progress.outOfScope()).singleElement().satisfies(stray -> {
            assertThat(stray.operationId()).isEqualTo(99L);
            assertThat(stray.operationName()).isEqualTo("Nešto drugo");
            assertThat(stray.donePieces()).isEqualTo(250);
        });
    }

    @Test
    @DisplayName("a finished product names no bottleneck and stops at 100 %")
    void finishedProductIsFinished() {
        OrderProgress progress = calculate(
                List.of(requirement("x1", 1, 1, 10), requirement("x2", 2, 2, 10)),
                List.of(output(1, 10), output(2, 20)));

        ProductProgress product = progress.products().get(0);
        assertThat(product.wholeProductsDone()).isEqualTo(10);
        assertThat(product.percent()).isEqualByComparingTo("100.0");
        assertThat(product.bottleneckOperationName()).isNull();
        assertThat(product.bottleneckOperationId()).isNull();
        assertThat(progress.percent()).isEqualByComparingTo("100.0");
    }

    @Test
    @DisplayName("an operation nobody has touched leaves the product at zero, whatever the rest did")
    void oneUntouchedOperationHoldsTheProductBack() {
        OrderProgress progress = calculate(
                List.of(requirement("x1", 1, 1, 10), requirement("x2", 2, 1, 10)),
                List.of(output(1, 10)));

        assertThat(progress.products().get(0).wholeProductsDone()).isZero();
        assertThat(progress.products().get(0).bottleneckOperationName()).isEqualTo("x2");
        assertThat(progress.products().get(0).bottleneckOperationId()).isEqualTo(2L);
        // Half the work is genuinely done, and the order says so.
        assertThat(progress.percent()).isEqualByComparingTo("50.0");
    }

    @Test
    @DisplayName("the percentage is truncated: nearly finished is not finished")
    void percentIsTruncatedNotRounded() {
        OrderProgress progress = calculate(
                List.of(requirement("x1", 1, 1, 1000)),
                List.of(output(1, 999)));

        assertThat(progress.percent()).isEqualByComparingTo("99.9");
    }

    @Test
    @DisplayName("every order asked about gets an answer, including one with nothing on it")
    void everyRequestedOrderIsAnswered() {
        Map<Long, OrderProgress> progress = OrderProgressCalculator.calculate(
                List.of(), List.of(), Map.of(), Map.of(), Map.of(), List.of(1L, 2L, 3L));

        assertThat(progress).containsOnlyKeys(1L, 2L, 3L);
        assertThat(progress.get(2L).scopeDefined()).isFalse();
    }

    @Test
    @DisplayName("two lines of the same product are one product group, with their quantities added")
    void twoLinesOfOneProductAreCountedTogether() {
        // Work is recorded against an order and an operation, so two lines of the
        // same product cannot be told apart. They are reported as one group
        // rather than guessed at.
        OrderProgress progress = calculate(
                List.of(requirement(LINE, "x1", 1, 1, 10),
                        requirement(LINE + 1, "x1", 1, 1, 30)),
                List.of(output(1, 12)));

        assertThat(progress.products()).hasSize(1);
        ProductProgress product = progress.products().get(0);
        assertThat(product.lineItemIds()).containsExactly(LINE, LINE + 1);
        assertThat(product.requiredProducts()).isEqualTo(40);
        assertThat(product.wholeProductsDone()).isEqualTo(12);
        assertThat(progress.requiredPieces()).isEqualTo(40);
    }

    // ── The SPEC's worked example: variants, a group, the range ────────────
    // docs/specs/varijante-i-grupe-operacija-SPEC.md §6.4, pinned verbatim.

    @Nested
    @DisplayName("SPEC 6.4: nalog 80 — dve varijante, grupa presa, raspon gotovih")
    class SpecWorkedExample {

        private static final long LINE_601 = 601, LINE_602 = 602;
        private static final long GROUP_PRESA = 300;

        private Map<Long, OrderProgress> run(List<OperationOutputRow> output) {
            List<ScopeRequirementRow> rows = List.of(
                    spec(LINE_601, 900L, 7000, "Sečenje", null, null, 1, 100),
                    spec(LINE_601, 900L, 7011, "Presovanje – nova presa", GROUP_PRESA, "Presovanje", 1, 100),
                    spec(LINE_601, 900L, 7001, "Montaža šrafa prohrom", null, null, 2, 100),
                    spec(LINE_601, 900L, 7002, "Montaža navrtke Al", null, null, 1, 100),
                    spec(LINE_602, 901L, 7000, "Sečenje", null, null, 1, 50),
                    spec(LINE_602, 901L, 7011, "Presovanje – nova presa", GROUP_PRESA, "Presovanje", 1, 50),
                    spec(LINE_602, 901L, 7001, "Montaža šrafa prohrom", null, null, 2, 50),
                    spec(LINE_602, 901L, 7003, "Montaža navrtke Cu", null, null, 1, 50));
            Map<Long, com.aleksandarparipovic.marel_app.production_order_progress.dto.OperationKey> keys = Map.of(
                    7010L, new com.aleksandarparipovic.marel_app.production_order_progress.dto.OperationKey(GROUP_PRESA, "Presovanje"),
                    7011L, new com.aleksandarparipovic.marel_app.production_order_progress.dto.OperationKey(GROUP_PRESA, "Presovanje"));
            return OrderProgressCalculator.calculate(rows, output, keys, Map.of(), Map.of(), List.of(ORDER));
        }

        @Test
        @DisplayName("napredak rada je jedan tačan broj: 350 od 750")
        void workMeasureIsExact() {
            OrderProgress progress = run(List.of(
                    output(7000, 120), output(7010, 30), output(7011, 80),
                    output(7001, 60), output(7002, 40), output(7003, 20))).get(ORDER);

            assertThat(progress.requiredPieces()).isEqualTo(750);
            assertThat(progress.donePieces()).isEqualTo(350);
            // Truncated, as everywhere: 46,66… reads 46,6, never 46,7.
            assertThat(progress.percent()).isEqualByComparingTo("46.6");
        }

        @Test
        @DisplayName("rad na staroj presi se broji kroz grupu, ne pada van razrade")
        void groupUnionCountsTheOldPress() {
            OrderProgress progress = run(List.of(
                    output(7000, 120), output(7010, 30), output(7011, 80),
                    output(7001, 60), output(7002, 40), output(7003, 20))).get(ORDER);

            assertThat(progress.outOfScope()).isEmpty();
            OperationProgress group = progress.products().get(0).operations().stream()
                    .filter(o -> o.operationGroupId() != null)
                    .findFirst().orElseThrow();
            assertThat(group.operationGroupId()).isEqualTo(GROUP_PRESA);
            assertThat(group.operationGroupName()).isEqualTo("Presovanje");
            assertThat(group.operationId()).isEqualTo(7011L); // razrada's default member
            assertThat(group.donePieces()).isEqualTo(110);    // 30 + 80, the union
            assertThat(group.requiredPieces()).isEqualTo(150);
        }

        @Test
        @DisplayName("gotovi proizvodi su raspon 10–30 od 150, po stavkama 0–30 i 0–20")
        void finishedGoodsAreARange() {
            OrderProgress progress = run(List.of(
                    output(7000, 120), output(7010, 30), output(7011, 80),
                    output(7001, 60), output(7002, 40), output(7003, 20))).get(ORDER);

            ProductProgress product = progress.products().get(0);
            assertThat(product.requiredProducts()).isEqualTo(150);
            // min 10: sečenje 100→601/20→602, presovanje 100→601/10→602, ceo
            // šraf 602 → 601 bez šrafa (0), 602 ograničen presovanjem (10).
            assertThat(product.wholeProductsDone()).isEqualTo(10);
            // max 30: šraf (60 kom = 30 proizvoda) je usko grlo cele količine.
            assertThat(product.wholeProductsDoneMax()).isEqualTo(30);
            assertThat(product.percent()).isEqualByComparingTo("6.6");
            assertThat(product.percentMax()).isEqualByComparingTo("20.0");
            assertThat(product.bottleneckOperationName()).isEqualTo("Montaža šrafa prohrom");

            assertThat(product.lines()).hasSize(2);
            var line601 = product.lines().stream()
                    .filter(l -> l.lineItemId() == LINE_601).findFirst().orElseThrow();
            var line602 = product.lines().stream()
                    .filter(l -> l.lineItemId() == LINE_602).findFirst().orElseThrow();
            assertThat(line601.minFinished()).isZero();
            assertThat(line601.maxFinished()).isEqualTo(30);
            assertThat(line601.productVariantId()).isEqualTo(900L);
            assertThat(line602.minFinished()).isZero();
            assertThat(line602.maxFinished()).isEqualTo(20);
        }

        @Test
        @DisplayName("bez deljene dvosmislenosti raspon se sklapa u jedan broj")
        void rangeCollapsesWhenNothingIsShared() {
            // Only the per-line operations worked: nothing ambiguous yet.
            OrderProgress progress = run(List.of(
                    output(7002, 40), output(7003, 20))).get(ORDER);

            ProductProgress product = progress.products().get(0);
            // Sečenje/presovanje/šraf untouched → zero finished in every reading.
            assertThat(product.wholeProductsDone()).isEqualTo(product.wholeProductsDoneMax());
            assertThat(product.wholeProductsDone()).isZero();
        }

        private static ScopeRequirementRow spec(
                long lineId, Long variantId, long operationId, String name,
                Long groupId, String groupName, int units, int quantity) {
            return new SpecRow(lineId, variantId, operationId, name, groupId, groupName, units, quantity);
        }

        private record SpecRow(
                long lineId, Long variantId, long operationId, String name,
                Long groupId, String groupName, int units, int quantity)
                implements ScopeRequirementRow {
            @Override public Long getOrderId() { return ORDER; }
            @Override public Long getLineItemId() { return lineId; }
            @Override public Long getProductId() { return PRODUCT; }
            @Override public String getProductName() { return "IVS PA 450"; }
            @Override public Long getOperationId() { return operationId; }
            @Override public String getOperationName() { return name; }
            @Override public Integer getUnitsPerProduct() { return units; }
            @Override public Integer getLineQuantity() { return quantity; }
            @Override public Long getOperationGroupId() { return groupId; }
            @Override public String getOperationGroupName() { return groupName; }
            @Override public Long getProductVariantId() { return variantId; }
            @Override public String getVariantLabel() { return variantId == null ? null : "Prohrom / …"; }
        }
    }

    // ── V89: uslovna operacija — predlog 2026-12-07, odeljak 6 ─────────────
    // Sečenje lima (10) ide SAMO uz Štancovanje obično (11); HICO (12) ga ne
    // treba; 11 i 12 su grupa 500. Formula V-a (odluka vlasnika 07.12):
    // R_eff = min(plan, max(D_sečenja, komadi kroz okidače)).

    @Nested
    @DisplayName("V89: sečenje je uslovno — zahtev prati obično štancovanje")
    class ConditionalOperation {

        private static final long SECENJE = 10, OBICNO = 11, HICO = 12, SAVIJANJE = 13;
        private static final long GRUPA = 500;

        private OrderProgress run(List<OperationOutputRow> output) {
            List<ScopeRequirementRow> rows = List.of(
                    row(SECENJE, "Sečenje lima", null, null),
                    row(OBICNO, "Štancovanje obično", GRUPA, "Štancovanje"),
                    row(SAVIJANJE, "Savijanje ivice", null, null));
            Map<Long, com.aleksandarparipovic.marel_app.production_order_progress.dto.OperationKey> keys = Map.of(
                    OBICNO, new com.aleksandarparipovic.marel_app.production_order_progress.dto.OperationKey(GRUPA, "Štancovanje"),
                    HICO, new com.aleksandarparipovic.marel_app.production_order_progress.dto.OperationKey(GRUPA, "Štancovanje"));
            return OrderProgressCalculator.calculate(
                            rows, output, keys, Map.of(), Map.of(), List.of(ORDER),
                            Map.of(SECENJE, List.of(OBICNO)))
                    .get(ORDER);
        }

        @Test
        @DisplayName("sve na HICO: sečenje ispada iz imenioca i nalog stiže do 100 %")
        void allHico() {
            OrderProgress progress = run(List.of(output(HICO, 100), output(SAVIJANJE, 100)));

            assertThat(progress.requiredPieces()).isEqualTo(200); // bez sečenja
            assertThat(progress.percent()).isEqualByComparingTo("100.0");
            OperationProgress secenje = operation(progress, SECENJE);
            assertThat(secenje.requiredPieces()).isZero();
            // Gotovi proizvodi: svih 100 je gotovo i bez ijednog sečenja.
            assertThat(progress.products().get(0).wholeProductsDone()).isEqualTo(100);
            assertThat(progress.products().get(0).wholeProductsDoneMax()).isEqualTo(100);
        }

        @Test
        @DisplayName("sve klasično: zahtev je pun, kao i pre V89")
        void allClassic() {
            OrderProgress progress = run(List.of(
                    output(SECENJE, 100), output(OBICNO, 100), output(SAVIJANJE, 100)));

            assertThat(progress.requiredPieces()).isEqualTo(300);
            assertThat(progress.percent()).isEqualByComparingTo("100.0");
            assertThat(operation(progress, SECENJE).requiredPieces()).isEqualTo(100);
        }

        @Test
        @DisplayName("mešovito 60 HICO + 40 klasično: sečenje treba tačno za 40")
        void mixedRoutes() {
            OrderProgress progress = run(List.of(
                    output(SECENJE, 40), output(OBICNO, 40), output(HICO, 60),
                    output(SAVIJANJE, 100)));

            OperationProgress secenje = operation(progress, SECENJE);
            assertThat(secenje.requiredPieces()).isEqualTo(40);
            assertThat(progress.requiredPieces()).isEqualTo(240);
            assertThat(progress.percent()).isEqualByComparingTo("100.0");
            assertThat(progress.products().get(0).wholeProductsDone()).isEqualTo(100);
        }

        @Test
        @DisplayName("V-a: sečenje UNAPRED se broji čim je urađeno i ne obara procenat")
        void cutAheadCountsAtOnce() {
            OrderProgress progress = run(List.of(output(SECENJE, 100)));

            OperationProgress secenje = operation(progress, SECENJE);
            // max(D, kroz okidače) = max(100, 0) → zahtev ostaje pun i rad se broji.
            assertThat(secenje.requiredPieces()).isEqualTo(100);
            assertThat(secenje.countedPieces()).isEqualTo(100);
            assertThat(progress.requiredPieces()).isEqualTo(300);
            assertThat(progress.percent()).isEqualByComparingTo("33.3");
        }

        @Test
        @DisplayName("na pola: 50 kroz HICO bez sečenja već daje gotove komade")
        void midwayThroughHico() {
            OrderProgress progress = run(List.of(output(HICO, 50), output(SAVIJANJE, 50)));

            // Zahtev za sečenjem je 0 (ništa nije išlo klasično), pa je 50
            // komada zaista gotovo; ostatak naloga tek treba da se radi.
            assertThat(operation(progress, SECENJE).requiredPieces()).isZero();
            assertThat(progress.products().get(0).wholeProductsDoneMax()).isEqualTo(50);
            assertThat(progress.percent()).isEqualByComparingTo("50.0");
        }

        @Test
        @DisplayName("2026-12-10: uslovna GRUPA (sečenje obično + PANCO) — zahtev prati okidač, mašine se sabiraju")
        void conditionalGroupPoolsItsMachines() {
            long panco = 14, grupaSecenja = 600;
            List<ScopeRequirementRow> rows = List.of(
                    row(SECENJE, "Sečenje lima", grupaSecenja, "Sečenje"),
                    row(OBICNO, "Štancovanje obično", GRUPA, "Štancovanje"),
                    row(SAVIJANJE, "Savijanje ivice", null, null));
            var stamping = new com.aleksandarparipovic.marel_app.production_order_progress.dto.OperationKey(
                    GRUPA, "Štancovanje", false);
            var cutting = new com.aleksandarparipovic.marel_app.production_order_progress.dto.OperationKey(
                    grupaSecenja, "Sečenje", true);
            Map<Long, com.aleksandarparipovic.marel_app.production_order_progress.dto.OperationKey> keys = Map.of(
                    OBICNO, stamping, HICO, stamping, SECENJE, cutting, panco, cutting);

            // 40 klasično štancovano (pa 40 treba seći), 60 kroz HICO; sečeno 25 + 15 na dve mašine.
            OrderProgress progress = OrderProgressCalculator.calculate(
                            rows,
                            List.of(output(OBICNO, 40), output(HICO, 60),
                                    output(SECENJE, 25), output(panco, 15), output(SAVIJANJE, 100)),
                            keys, Map.of(), Map.of(), List.of(ORDER),
                            Map.of(SECENJE, List.of(OBICNO), panco, List.of(OBICNO)))
                    .get(ORDER);

            OperationProgress secenje = operation(progress, SECENJE);
            assertThat(secenje.requiredPieces()).isEqualTo(40);
            assertThat(secenje.countedPieces()).isEqualTo(40);
            assertThat(progress.percent()).isEqualByComparingTo("100.0");
        }

        private OperationProgress operation(OrderProgress progress, long operationId) {
            return progress.products().get(0).operations().stream()
                    .filter(o -> o.operationId() == operationId)
                    .findFirst().orElseThrow();
        }

        private ScopeRequirementRow row(long operationId, String name, Long groupId, String groupName) {
            return new V89Row(operationId, name, groupId, groupName);
        }

        private record V89Row(long operationId, String name, Long groupId, String groupName)
                implements ScopeRequirementRow {
            @Override public Long getOrderId() { return ORDER; }
            @Override public Long getLineItemId() { return LINE; }
            @Override public Long getProductId() { return PRODUCT; }
            @Override public String getProductName() { return "Poklopac PA-450"; }
            @Override public Long getOperationId() { return operationId; }
            @Override public String getOperationName() { return name; }
            @Override public Integer getUnitsPerProduct() { return 1; }
            @Override public Integer getLineQuantity() { return 100; }
            @Override public Long getOperationGroupId() { return groupId; }
            @Override public String getOperationGroupName() { return groupName; }
            @Override public Long getProductVariantId() { return null; }
            @Override public String getVariantLabel() { return null; }
        }
    }

    // ── Fixtures ────────────────────────────────────────────────────────────

    private static OrderProgress calculate(
            List<ScopeRequirementRow> requirements, List<OperationOutputRow> output) {
        return OrderProgressCalculator
                .calculate(requirements, output, Map.of(), Map.of(), Map.of(), List.of(ORDER))
                .get(ORDER);
    }

    private static ScopeRequirementRow requirement(
            String operationName, long operationId, int unitsPerProduct, int lineQuantity) {
        return requirement(LINE, operationName, operationId, unitsPerProduct, lineQuantity);
    }

    private static ScopeRequirementRow requirement(
            Long lineId, String operationName, long operationId, int unitsPerProduct, int lineQuantity) {
        return new Requirement(lineId, operationId, operationName, unitsPerProduct, lineQuantity);
    }

    private static OperationOutputRow output(long operationId, long done) {
        return output(operationId, done, 0);
    }

    private static OperationOutputRow output(long operationId, long done, long scrap) {
        return new Output(operationId, done, scrap);
    }

    private record Requirement(
            Long lineId, Long operationId, String operationName, Integer units, Integer quantity)
            implements ScopeRequirementRow {

        Requirement(Long lineId, long operationId, String operationName, int units, int quantity) {
            this(lineId, Long.valueOf(operationId), operationName, Integer.valueOf(units), Integer.valueOf(quantity));
        }

        @Override public Long getOrderId() { return ORDER; }
        @Override public Long getLineItemId() { return lineId; }
        @Override public Long getProductId() { return PRODUCT; }
        @Override public String getProductName() { return "Proizvod"; }
        @Override public Long getOperationId() { return operationId; }
        @Override public String getOperationName() { return operationName; }
        @Override public Integer getUnitsPerProduct() { return units; }
        @Override public Integer getLineQuantity() { return quantity; }
        @Override public Long getOperationGroupId() { return null; }
        @Override public String getOperationGroupName() { return null; }
        @Override public Long getProductVariantId() { return null; }
        @Override public String getVariantLabel() { return null; }
    }

    private record Output(Long operationId, Long done, Long scrap) implements OperationOutputRow {

        Output(long operationId, long done, long scrap) {
            this(Long.valueOf(operationId), Long.valueOf(done), Long.valueOf(scrap));
        }

        @Override public Long getOrderId() { return ORDER; }
        @Override public Long getOperationId() { return operationId; }
        @Override public Long getDonePieces() { return done; }
        @Override public Long getScrapPieces() { return scrap; }
    }
}
