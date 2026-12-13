package com.aleksandarparipovic.marel_app.customer;

import com.aleksandarparipovic.marel_app.common.ConflictException;
import com.aleksandarparipovic.marel_app.customer.dto.CustomerDeletePreview;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

/**
 * Deleting a customer outright — for one entered by mistake, never for one the
 * factory has worked for.
 *
 * <p><b>The rule.</b> A customer may be deleted ONLY when no order of any kind
 * ever named them — production orders and sample orders, archived and
 * cancelled ones included, because an archived order is still history somebody
 * may have to read. A customer with orders is archived instead, exactly as the
 * entity's own comment promises ("deactivated, never deleted") — this service
 * is the one narrow exception for rows that never meant anything.
 *
 * <p><b>Two locks on the same door</b> ({@code ProductDeletionService}
 * pattern): the counts below are the readable refusal; the V12 foreign keys,
 * which carry no ON DELETE, are the hard one. An order booked between the
 * check and the delete makes the database refuse the statement.
 *
 * <p><b>What goes with it:</b> the customer's frequent variants (ON DELETE
 * CASCADE — preferences that mean nothing without the customer). The audit
 * triggers on both tables record every deleted row with the actor.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class CustomerDeletionService {

    private final CustomerRepository customerRepository;
    private final EntityManager entityManager;

    /** Where this customer is named, counted; empty blockers means delete is allowed. */
    @Transactional(readOnly = true)
    public CustomerDeletePreview preview(Long id) {
        require(id);
        List<String> blockers = new ArrayList<>();

        long productionOrders = count(
                "SELECT count(*) FROM production_orders WHERE customer_id = :id", id);
        if (productionOrders > 0) {
            blockers.add("Za kupca postoje proizvodni nalozi (%d)."
                    .formatted(productionOrders));
        }

        long sampleOrders = count(
                "SELECT count(*) FROM sample_orders WHERE customer_id = :id", id);
        if (sampleOrders > 0) {
            blockers.add("Za kupca postoje nalozi za izradu uzoraka (%d)."
                    .formatted(sampleOrders));
        }

        long frequentVariants = count(
                "SELECT count(*) FROM customer_frequent_variants WHERE customer_id = :id", id);

        return new CustomerDeletePreview(blockers.isEmpty(), List.copyOf(blockers), frequentVariants);
    }

    /**
     * Delete one customer no order ever named. The guard is re-run here rather
     * than trusted from the dialog — an order could have been booked after the
     * preview was read.
     */
    @Transactional
    public void delete(Long id) {
        Customer customer = require(id);

        // Serialises two deletes of the same customer; the V12 FKs are what
        // make a concurrent ORDER impossible to lose.
        entityManager.createNativeQuery("SELECT id FROM customers WHERE id = :id FOR UPDATE")
                .setParameter("id", id)
                .getResultList();

        CustomerDeletePreview preview = preview(id);
        if (!preview.deletable()) {
            throw new ConflictException(
                    "Kupac ne može da se obriše jer za njega postoje nalozi: "
                            + String.join(" ", preview.blockers())
                            + " Umesto brisanja, arhivirajte ga — istorija ostaje zabeležena.");
        }

        String name = customer.getName();
        customerRepository.delete(customer);
        entityManager.flush();
        log.info("Customer {} ({}) deleted outright; it had no orders of any kind.", id, name);
    }

    private Customer require(Long id) {
        return customerRepository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Kupac nije pronađen: " + id));
    }

    private long count(String sql, Long id) {
        Object result = entityManager.createNativeQuery(sql)
                .setParameter("id", id)
                .getSingleResult();
        return ((Number) result).longValue();
    }
}
