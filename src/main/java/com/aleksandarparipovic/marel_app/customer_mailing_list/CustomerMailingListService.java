package com.aleksandarparipovic.marel_app.customer_mailing_list;

import com.aleksandarparipovic.marel_app.common.ConflictException;
import com.aleksandarparipovic.marel_app.customer.Customer;
import com.aleksandarparipovic.marel_app.customer.CustomerRepository;
import com.aleksandarparipovic.marel_app.customer_mailing_list.dto.CustomerMailingListDtos.Row;
import com.aleksandarparipovic.marel_app.mailing_list.MailingList;
import com.aleksandarparipovic.marel_app.mailing_list.MailingListRepository;
import com.aleksandarparipovic.marel_app.mailing_list.MailingListVisibility;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * The mailing lists defined for a customer, one of them starred.
 *
 * <p>Exactly one is PRIMARY while the customer has any: the first one takes the
 * star by itself, the star can only be MOVED, and removing the starred list
 * hands it to the oldest remaining one.
 *
 * <p>GLOBAL lists only: a list somebody else booking the order cannot use would
 * be a trap, and the picker offers private lists to nobody but their owner.
 */
@Service
@RequiredArgsConstructor
public class CustomerMailingListService {

    private final CustomerMailingListRepository repository;
    private final CustomerRepository customerRepository;
    private final MailingListRepository mailingListRepository;

    @Transactional(readOnly = true)
    public List<Row> list(Long customerId) {
        requireCustomer(customerId);
        return rows(customerId);
    }

    @Transactional
    public List<Row> add(Long customerId, Long mailingListId) {
        Customer customer = requireCustomer(customerId);
        MailingList list = mailingListRepository.findById(mailingListId)
                .orElseThrow(() -> new EntityNotFoundException("Mejling lista nije pronađena: " + mailingListId));

        if (list.isArchived()) {
            throw new ConflictException("Arhivirana lista ne može da se doda kupcu.");
        }
        if (list.getVisibility() != MailingListVisibility.GLOBAL) {
            throw new ConflictException("Kupcu može da se doda samo globalna (zajednička) lista.");
        }

        List<CustomerMailingList> existing = repository.findByCustomerIdOrderByPrimaryDescIdAsc(customerId);
        if (existing.stream().anyMatch(row -> row.getMailingList().getId().equals(mailingListId))) {
            throw new ConflictException("Ta lista je već dodata ovom kupcu.");
        }

        repository.saveAndFlush(CustomerMailingList.builder()
                .customer(customer)
                .mailingList(list)
                .primary(existing.stream().noneMatch(CustomerMailingList::isPrimary))
                .build());
        return rows(customerId);
    }

    /** Moves the star to this list; the one that had it stays, just not starred. */
    @Transactional
    public List<Row> makePrimary(Long customerId, Long mailingListId) {
        CustomerMailingList row = load(customerId, mailingListId);
        if (!row.isPrimary()) {
            if (!row.isUsable()) {
                throw new ConflictException("Lista više nije u upotrebi, pa ne može da bude glavna.");
            }
            repository.clearPrimary(customerId);
            // clearPrimary cleared the persistence context — read the row again.
            CustomerMailingList fresh = load(customerId, mailingListId);
            fresh.setPrimary(true);
            repository.saveAndFlush(fresh);
        }
        return rows(customerId);
    }

    @Transactional
    public List<Row> remove(Long customerId, Long mailingListId) {
        CustomerMailingList row = load(customerId, mailingListId);
        boolean wasPrimary = row.isPrimary();
        repository.delete(row);
        repository.flush();

        if (wasPrimary) {
            List<CustomerMailingList> rest = repository.findByCustomerIdOrderByPrimaryDescIdAsc(customerId);
            // The oldest the form can actually use; failing that, simply the oldest.
            rest.stream().filter(CustomerMailingList::isUsable).findFirst()
                    .or(() -> rest.stream().findFirst())
                    .ifPresent(next -> {
                        next.setPrimary(true);
                        repository.saveAndFlush(next);
                    });
        }
        return rows(customerId);
    }

    private List<Row> rows(Long customerId) {
        return repository.findByCustomerIdOrderByPrimaryDescIdAsc(customerId)
                .stream()
                .map(row -> new Row(
                        row.getMailingList().getId(),
                        row.getMailingList().getName(),
                        row.isPrimary(),
                        row.isUsable()))
                .toList();
    }

    private CustomerMailingList load(Long customerId, Long mailingListId) {
        return repository.findByCustomerIdAndMailingListId(customerId, mailingListId)
                .orElseThrow(() -> new EntityNotFoundException("Ta lista nije dodata ovom kupcu."));
    }

    private Customer requireCustomer(Long customerId) {
        return customerRepository.findById(customerId)
                .orElseThrow(() -> new EntityNotFoundException("Kupac nije pronađen: " + customerId));
    }
}
