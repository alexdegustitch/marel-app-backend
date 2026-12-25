package com.aleksandarparipovic.marel_app.operation;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Where a NEW operation goes when the user says "it is done after this one" /
 * "before that one". The answer is a step of its own: right after the first,
 * or, when only the second is named, right before it. Whoever already stands on
 * that step moves one down, and so does whoever that would run into; the order
 * among the existing operations never changes, and operations on one step (a
 * group, parallel work) move together because only the number is looked at.
 *
 * <p>This is WHEN the operation is done, never WHETHER: a condition is
 * {@link OperationDependency}.
 *
 * @param step  the new operation's step
 * @param moved existing operations whose step changes, id to new step
 */
record OperationPlacement(int step, Map<Long, Integer> moved) {

    /** An operation of the product as the placement sees it; {@code step} null = not placed yet. */
    record Placed(Long id, String name, Integer step, boolean archived) {
    }

    /**
     * @param product every operation of the product, archived ones too: a group
     *                may hold both, and its members share one step
     * @param after   the operation the new one follows, or null
     * @param before  the operation the new one precedes, or null
     */
    static OperationPlacement between(Collection<Placed> product, Placed after, Placed before) {
        if (after == null && before == null) {
            throw new IllegalArgumentException("Izaberite posle koje ili pre koje operacije se radi.");
        }
        if (after != null && before != null && after.id().equals(before.id())) {
            throw new IllegalArgumentException("Ista operacija ne može biti i pre i posle nove operacije.");
        }

        // A product whose order was never set starts it here: the named
        // operations are the only ones whose order the user has told.
        if (product.stream().allMatch(p -> p.archived() || p.step() == null)) {
            Map<Long, Integer> moved = new LinkedHashMap<>();
            int step = 1;
            if (after != null) {
                moved.put(after.id(), step++);
            }
            if (before != null) {
                moved.put(before.id(), step + 1);
            }
            return new OperationPlacement(step, moved);
        }

        requirePlaced(after);
        requirePlaced(before);
        if (after != null && before != null && after.step() >= before.step()) {
            throw new IllegalArgumentException(Objects.equals(after.step(), before.step())
                    ? "„" + after.name() + "“ i „" + before.name()
                            + "“ rade se u istom koraku, pa nova operacija ne može između njih."
                    : "„" + after.name() + "“ se radi posle „" + before.name()
                            + "“, pa nova operacija ne može između njih.");
        }

        int step = after != null ? after.step() + 1 : before.step();
        // The unbroken run of taken steps from here on; a gap absorbs the move.
        int end = step;
        while (isTaken(product, end)) {
            end++;
        }
        Map<Long, Integer> moved = new LinkedHashMap<>();
        for (Placed p : product) {
            if (p.step() != null && p.step() >= step && p.step() < end) {
                moved.put(p.id(), p.step() + 1);
            }
        }
        return new OperationPlacement(step, moved);
    }

    private static boolean isTaken(Collection<Placed> product, int step) {
        return product.stream().anyMatch(p -> p.step() != null && p.step() == step);
    }

    private static void requirePlaced(Placed anchor) {
        if (anchor != null && anchor.step() == null) {
            throw new IllegalArgumentException("Operacija „" + anchor.name()
                    + "“ još nema korak. Prvo joj odredite mesto u redosledu izrade.");
        }
    }
}
