package com.aleksandarparipovic.marel_app;

import com.aleksandarparipovic.marel_app.common.ConflictException;
import com.aleksandarparipovic.marel_app.customer.CustomerService;
import com.aleksandarparipovic.marel_app.customer.dto.CustomerCreateRequest;
import com.aleksandarparipovic.marel_app.customer.dto.CustomerOptionDto;
import com.aleksandarparipovic.marel_app.customer_mailing_list.CustomerMailingListService;
import com.aleksandarparipovic.marel_app.customer_mailing_list.dto.CustomerMailingListDtos.Row;
import com.aleksandarparipovic.marel_app.mailing_list.MailingList;
import com.aleksandarparipovic.marel_app.mailing_list.MailingListRepository;
import com.aleksandarparipovic.marel_app.mailing_list.MailingListVisibility;
import com.aleksandarparipovic.marel_app.support.AbstractIntegrationTest;
import com.aleksandarparipovic.marel_app.user.UserRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityNotFoundException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * A customer's mailing lists (V107).
 *
 * <p>What must stay true: while a customer has any list, exactly one is starred;
 * the star only moves; and the order form is never handed a list it could not
 * attach.
 */
@Transactional
class CustomerMailingListsIT extends AbstractIntegrationTest {

    private static final AtomicInteger COUNTER = new AtomicInteger();

    @Autowired private CustomerMailingListService service;
    @Autowired private CustomerService customerService;
    @Autowired private MailingListRepository mailingListRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private EntityManager entityManager;

    private Long customer() {
        CustomerCreateRequest request = new CustomerCreateRequest();
        request.setName("Kupac liste " + COUNTER.incrementAndGet());
        return customerService.create(request).getId();
    }

    private Long list(MailingListVisibility visibility) {
        return mailingListRepository.saveAndFlush(MailingList.builder()
                .name("IT lista " + COUNTER.incrementAndGet())
                .ownerUser(userRepository.findAll().getFirst())
                .visibility(visibility)
                .build()).getId();
    }

    private Long globalList() {
        return list(MailingListVisibility.GLOBAL);
    }

    private void archive(Long listId) {
        mailingListRepository.findById(listId).orElseThrow().setArchivedAt(OffsetDateTime.now());
        entityManager.flush();
        entityManager.clear();
    }

    private static List<Long> starred(List<Row> rows) {
        return rows.stream().filter(Row::primary).map(Row::mailingListId).toList();
    }

    private CustomerOptionDto option(Long customerId) {
        entityManager.flush();
        entityManager.clear();
        return customerService.options().stream().filter(o -> o.id().equals(customerId)).findFirst().orElseThrow();
    }

    @Test
    @DisplayName("the first list takes the star, later ones do not")
    void firstIsStarred() {
        Long customer = customer();
        Long a = globalList();
        Long b = globalList();

        service.add(customer, a);
        List<Row> rows = service.add(customer, b);

        assertThat(rows).extracting(Row::mailingListId).containsExactly(a, b);
        assertThat(starred(rows)).containsExactly(a);
    }

    @Test
    @DisplayName("the star moves, and the order form gets the starred list first")
    void starMoves() {
        Long customer = customer();
        Long a = globalList();
        Long b = globalList();
        service.add(customer, a);
        service.add(customer, b);

        assertThat(starred(service.makePrimary(customer, b))).containsExactly(b);
        assertThat(starred(service.makePrimary(customer, b))).containsExactly(b);

        CustomerOptionDto option = option(customer);
        assertThat(option.defaultMailingListId()).isEqualTo(b);
        assertThat(option.mailingListIds()).containsExactly(b, a);
    }

    @Test
    @DisplayName("removing the starred list hands the star to one the form can use")
    void removingHandsTheStarOn() {
        Long customer = customer();
        Long a = globalList();
        Long b = globalList();
        Long c = globalList();
        service.add(customer, a);
        service.add(customer, b);
        service.add(customer, c);
        archive(b);

        assertThat(starred(service.remove(customer, a))).containsExactly(c);
        assertThat(starred(service.remove(customer, c))).containsExactly(b);
        assertThat(service.remove(customer, b)).isEmpty();
    }

    @Test
    @DisplayName("only a live global list may be added, and only once")
    void refusals() {
        Long customer = customer();
        Long a = globalList();
        Long gone = globalList();
        archive(gone);
        service.add(customer, a);

        assertThatThrownBy(() -> service.add(customer, a)).isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> service.add(customer, gone)).isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> service.add(customer, list(MailingListVisibility.PRIVATE)))
                .isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> service.makePrimary(customer, globalList()))
                .isInstanceOf(EntityNotFoundException.class);
    }

    @Test
    @DisplayName("a list archived later stays on the customer but is not handed to the order form")
    void archivedIsNotOffered() {
        Long customer = customer();
        Long a = globalList();
        Long b = globalList();
        service.add(customer, a);
        service.add(customer, b);
        archive(a);

        assertThat(service.list(customer)).extracting(Row::usable).containsExactly(false, true);
        CustomerOptionDto option = option(customer);
        assertThat(option.defaultMailingListId()).isNull();
        assertThat(option.mailingListIds()).containsExactly(b);
    }

    @Test
    @DisplayName("one customer's lists and star do not touch another's")
    void perCustomer() {
        Long first = customer();
        Long second = customer();
        Long a = globalList();
        Long b = globalList();
        service.add(first, a);
        service.add(second, a);
        service.add(second, b);
        service.makePrimary(second, b);

        assertThat(starred(service.list(first))).containsExactly(a);
        assertThat(starred(service.list(second))).containsExactly(b);
    }
}
