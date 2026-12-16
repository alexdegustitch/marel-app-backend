package com.aleksandarparipovic.marel_app.customer_mailing_list;

import com.aleksandarparipovic.marel_app.customer_mailing_list.dto.CustomerMailingListDtos.AddRequest;
import com.aleksandarparipovic.marel_app.customer_mailing_list.dto.CustomerMailingListDtos.Row;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * A customer's mailing lists, addressed under the customer by the list's own id.
 * Gated by {@code CUSTOMER_VIEW} with the rest of {@code /api/customers/**}.
 *
 * <p>Every write answers with the whole set: adding or removing one can move
 * the star on another.
 */
@RestController
@RequestMapping("/api/customers/{customerId}/mailing-lists")
@RequiredArgsConstructor
public class CustomerMailingListController {

    private final CustomerMailingListService service;

    @GetMapping
    public ResponseEntity<List<Row>> list(@PathVariable Long customerId) {
        return ResponseEntity.ok(service.list(customerId));
    }

    @PostMapping
    public ResponseEntity<List<Row>> add(
            @PathVariable Long customerId,
            @Valid @RequestBody AddRequest request
    ) {
        return ResponseEntity.ok(service.add(customerId, request.mailingListId()));
    }

    @PutMapping("/{mailingListId}/primary")
    public ResponseEntity<List<Row>> makePrimary(
            @PathVariable Long customerId,
            @PathVariable Long mailingListId
    ) {
        return ResponseEntity.ok(service.makePrimary(customerId, mailingListId));
    }

    @DeleteMapping("/{mailingListId}")
    public ResponseEntity<List<Row>> remove(
            @PathVariable Long customerId,
            @PathVariable Long mailingListId
    ) {
        return ResponseEntity.ok(service.remove(customerId, mailingListId));
    }
}
