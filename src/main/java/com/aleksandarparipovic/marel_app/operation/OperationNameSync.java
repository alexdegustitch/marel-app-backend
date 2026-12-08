package com.aleksandarparipovic.marel_app.operation;

import com.aleksandarparipovic.marel_app.common.ConflictException;
import com.aleksandarparipovic.marel_app.operation.repository.OperationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * V92 — keeps template-named operations ({@code op_name_template} set) in
 * step with what fills their placeholders: the code or text of a bound value,
 * and the binding itself.
 *
 * <p>All-or-nothing: if any rebuilt name would collide with another operation
 * of the same product for the same set of values
 * ({@code uq_operations_product_op_name_binding_ci} covers archived rows too), nothing is renamed and the caller's whole change is refused with
 * the collisions named — so the šifarnik never ends half-renamed.
 */
@Service
@RequiredArgsConstructor
public class OperationNameSync {

    private final OperationRepository operationRepository;

    /** After a value's code or text changed: rebuilds every name it fills. Returns how many changed. */
    @Transactional(propagation = Propagation.MANDATORY)
    public int afterOptionChanged(Long optionId) {
        return rebuild(operationRepository.findTemplatedBoundToOption(optionId));
    }

    /**
     * After an attribute was renamed: its placeholders in operation templates
     * follow the new name. The names themselves do not change — a placeholder
     * is filled by the value, not by the attribute's name.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void afterAttributeRenamed(Long attributeId, String oldName, String newName) {
        for (Operation operation : operationRepository.findTemplatedBoundToAttribute(attributeId)) {
            operation.setOpNameTemplate(OperationNameTemplate.renamePlaceholder(
                    operation.getOpNameTemplate(), oldName, newName));
        }
    }

    /**
     * After the binding of these operations changed: each name is rebuilt from
     * its template. A template the new binding can no longer fill (a
     * placeholder's attribute was taken off) is dropped and the name stays as
     * it was — from then on it is a hand-written name.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public int afterBindingChanged(Collection<Operation> operations) {
        List<Operation> templated = new ArrayList<>();
        for (Operation operation : operations) {
            if (operation.getOpNameTemplate() == null) {
                continue;
            }
            if (OperationNameTemplate.render(operation.getOpNameTemplate(),
                    OperationNameTemplate.labelsOf(operation)) == null) {
                operation.setOpNameTemplate(null);
            } else {
                templated.add(operation);
            }
        }
        return rebuild(templated);
    }

    private int rebuild(List<Operation> operations) {
        Map<Operation, String> renames = new LinkedHashMap<>();
        for (Operation operation : operations) {
            String rebuilt = OperationNameTemplate.render(
                    operation.getOpNameTemplate(), OperationNameTemplate.labelsOf(operation));
            if (rebuilt != null && !rebuilt.isEmpty() && !rebuilt.equals(operation.getOpName())) {
                renames.put(operation, rebuilt);
            }
        }
        if (renames.isEmpty()) {
            return 0;
        }
        refuseCollisions(renames);
        renames.forEach(Operation::setOpName);
        operationRepository.saveAll(renames.keySet());
        return renames.size();
    }

    private void refuseCollisions(Map<Operation, String> renames) {
        Map<Long, List<Operation>> byProduct = new HashMap<>();
        for (Operation operation : renames.keySet()) {
            byProduct.computeIfAbsent(operation.getProduct().getId(), k -> new ArrayList<>()).add(operation);
        }
        List<String> collisions = new ArrayList<>();
        for (Map.Entry<Long, List<Operation>> entry : byProduct.entrySet()) {
            Set<Long> renamedIds = new HashSet<>();
            entry.getValue().forEach(o -> renamedIds.add(o.getId()));
            // V93 — a clash is the same name for the SAME set of values.
            Set<String> taken = new HashSet<>();
            for (Object[] row : operationRepository.findIdNameAndSignatureByProductId(entry.getKey())) {
                if (!renamedIds.contains((Long) row[0])) {
                    taken.add(row[1] + "|" + row[2]);
                }
            }
            for (Operation operation : entry.getValue()) {
                String newName = renames.get(operation);
                if (!taken.add(newName.toLowerCase(Locale.ROOT) + "|" + operation.getBindingSignature())) {
                    collisions.add("„" + newName + "“ (proizvod " + operation.getProduct().getProductName() + ")");
                }
            }
        }
        if (!collisions.isEmpty()) {
            throw new ConflictException(
                    "Promena bi dala naziv operacije koji na proizvodu već postoji za iste vrednosti atributa: "
                            + String.join(", ", collisions)
                            + ". Preimenujte ili obrišite postojeću operaciju, pa pokušajte ponovo.");
        }
    }
}
