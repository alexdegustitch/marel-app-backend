package com.aleksandarparipovic.marel_app.customer;

import com.aleksandarparipovic.marel_app.customer.dto.CustomerDto;
import com.aleksandarparipovic.marel_app.customer.dto.CustomerOptionDto;
import com.aleksandarparipovic.marel_app.customer_mailing_list.CustomerMailingList;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class CustomerMapper {

    public CustomerDto toDto(Customer c) {
        if (c == null) return null;

        return CustomerDto.builder()
                .id(c.getId())
                .code(c.getCode())
                .name(c.getName())
                .taxId(c.getTaxId())
                .website(c.getWebsite())
                .email(c.getEmail())
                .phone(c.getPhone())
                .active(c.getIsActive())
                .archivedAt(c.getArchivedAt())
                .build();
    }

    /** @param mailingLists the customer's lists, the starred one first */
    public CustomerOptionDto toOptionDto(Customer c, List<CustomerMailingList> mailingLists) {
        if (c == null) return null;
        // What the form cannot attach is not offered — nor selected by itself.
        List<CustomerMailingList> usable = mailingLists.stream().filter(CustomerMailingList::isUsable).toList();
        return new CustomerOptionDto(c.getId(), c.getName(), c.getCode(),
                usable.stream().filter(CustomerMailingList::isPrimary).findFirst()
                        .map(l -> l.getMailingList().getId()).orElse(null),
                usable.stream().map(l -> l.getMailingList().getId()).toList());
    }
}
