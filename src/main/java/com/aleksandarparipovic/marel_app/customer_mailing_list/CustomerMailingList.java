package com.aleksandarparipovic.marel_app.customer_mailing_list;

import com.aleksandarparipovic.marel_app.customer.Customer;
import com.aleksandarparipovic.marel_app.mailing_list.MailingList;
import jakarta.persistence.*;
import lombok.*;

import java.time.OffsetDateTime;

/**
 * One of the GLOBAL mailing lists defined for a customer.
 *
 * <p>A PREFERENCE, like {@code CustomerFrequentVariant}: it decides what the
 * order form offers, never who an existing order tells — an order keeps its own
 * snapshot of recipients. One row per customer is PRIMARY (the star), and that
 * is the list the form selects by itself.
 */
@Entity
@Table(name = "customer_mailing_lists")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CustomerMailingList {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "customer_id", nullable = false, updatable = false)
    private Customer customer;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "mailing_list_id", nullable = false, updatable = false)
    private MailingList mailingList;

    /** At most one per customer — uq_cml_one_primary_per_customer. */
    @Builder.Default
    @Column(name = "is_primary", nullable = false)
    private boolean primary = false;

    @Column(name = "created_at", nullable = false, updatable = false, insertable = false)
    private OffsetDateTime createdAt;

    /** Whether the order form may offer it: an archived or no longer global list cannot be attached by everybody. */
    public boolean isUsable() {
        return !mailingList.isArchived()
                && mailingList.getVisibility() == com.aleksandarparipovic.marel_app.mailing_list.MailingListVisibility.GLOBAL;
    }
}
