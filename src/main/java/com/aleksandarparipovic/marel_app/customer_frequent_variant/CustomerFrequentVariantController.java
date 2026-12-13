package com.aleksandarparipovic.marel_app.customer_frequent_variant;

import com.aleksandarparipovic.marel_app.customer_frequent_variant.dto.CustomerFrequentVariantDtos.CreateRequest;
import com.aleksandarparipovic.marel_app.customer_frequent_variant.dto.CustomerFrequentVariantDtos.Row;
import com.aleksandarparipovic.marel_app.customer_frequent_variant.dto.CustomerFrequentVariantDtos.UpdateRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * A customer's frequent variants, addressed under the customer the way
 * recipients are addressed under their order.
 *
 * <p>No matcher of its own in {@code SecurityConfig} — like the customer list
 * itself, this falls to {@code anyRequest().authenticated()}: whoever may book
 * an order may also record what the customer usually asks for.
 */
@RestController
@RequestMapping("/api/customers/{customerId}/frequent-variants")
@RequiredArgsConstructor
public class CustomerFrequentVariantController {

    private final CustomerFrequentVariantService service;

    /** All of them at once — the order form filters by product on its side. */
    @GetMapping
    public ResponseEntity<List<Row>> list(@PathVariable Long customerId) {
        return ResponseEntity.ok(service.list(customerId));
    }

    @PostMapping
    public ResponseEntity<Row> create(
            @PathVariable Long customerId,
            @Valid @RequestBody CreateRequest request
    ) {
        return ResponseEntity.ok(service.create(customerId, request));
    }

    @PatchMapping("/{id}")
    public ResponseEntity<Row> updateNote(
            @PathVariable Long customerId,
            @PathVariable Long id,
            @Valid @RequestBody UpdateRequest request
    ) {
        return ResponseEntity.ok(service.updateNote(customerId, id, request));
    }

    /**
     * Makes this row the one the order form fills in by itself for its
     * product; the product's previous primary row stays, just not primary.
     */
    @PutMapping("/{id}/primary")
    public ResponseEntity<Row> makePrimary(@PathVariable Long customerId, @PathVariable Long id) {
        return ResponseEntity.ok(service.makePrimary(customerId, id));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long customerId, @PathVariable Long id) {
        service.delete(customerId, id);
        return ResponseEntity.noContent().build();
    }
}
