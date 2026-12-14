package com.aleksandarparipovic.marel_app.customer;

import com.aleksandarparipovic.marel_app.common.ArchiveConfirmationRequest;
import com.aleksandarparipovic.marel_app.customer.dto.CustomerCreateRequest;
import com.aleksandarparipovic.marel_app.customer.dto.CustomerDeletePreview;
import com.aleksandarparipovic.marel_app.customer.dto.CustomerDetailStatsDto;
import com.aleksandarparipovic.marel_app.customer.dto.CustomerDto;
import com.aleksandarparipovic.marel_app.customer.dto.CustomerListRow;
import com.aleksandarparipovic.marel_app.customer.dto.CustomerOptionDto;
import com.aleksandarparipovic.marel_app.customer.dto.CustomerOrderRow;
import com.aleksandarparipovic.marel_app.customer.dto.CustomerProductTotalRow;
import com.aleksandarparipovic.marel_app.customer.dto.CustomerSampleOrderRow;
import com.aleksandarparipovic.marel_app.customer.dto.CustomerStatsDto;
import com.aleksandarparipovic.marel_app.customer.dto.CustomerTopProductRow;
import com.aleksandarparipovic.marel_app.customer.dto.CustomerUpdateRequest;
import com.aleksandarparipovic.marel_app.customer.dto.CustomerVariantTotalRow;
import com.aleksandarparipovic.marel_app.customer.dto.SetDefaultMailingListRequest;
import com.aleksandarparipovic.marel_app.production_order.ProductionOrderService;
import com.aleksandarparipovic.marel_app.sample_order.SampleOrderService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * The customer list.
 *
 * <p>No matcher of its own in {@code SecurityConfig}, which means it falls to
 * {@code anyRequest().authenticated()} — anybody signed in may read and maintain
 * it. That is deliberate rather than overlooked: whoever books an order needs to
 * be able to add the customer it is for, and a customer's name and tax id are
 * commercial details, not payroll or credentials.
 */
@RestController
@RequestMapping("/api/customers")
@RequiredArgsConstructor
public class CustomerController {

    private final CustomerService customerService;
    private final CustomerDeletionService customerDeletionService;

    /*
     * The customer's page lists the orders made for them. The orders are the
     * order services' to answer for — this controller only decides that the
     * question is asked from the customer's address.
     */
    private final ProductionOrderService productionOrderService;
    private final SampleOrderService sampleOrderService;

    @PostMapping
    public ResponseEntity<CustomerDto> create(@Valid @RequestBody CustomerCreateRequest request) {
        return ResponseEntity.ok(customerService.create(request));
    }

    /**
     * One box searches name, code and tax id together — see
     * CustomerSpecifications. Each row carries the order counts the list card
     * prints, so the page never asks per customer.
     *
     * @param hasActiveOrders true narrows to customers with an open production
     *                        order — what the board's KPI tile sends
     * @param sortBy          {@code name} (default), {@code code} or
     *                        {@code createdAt}; anything else falls back to name
     */
    @GetMapping
    public ResponseEntity<Page<CustomerListRow>> search(
            @RequestParam(required = false) String query,
            @RequestParam(required = false) Boolean active,
            @RequestParam(required = false) Boolean hasActiveOrders,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "25") int size,
            @RequestParam(defaultValue = "ASC") Sort.Direction direction,
            @RequestParam(defaultValue = "name") String sortBy
    ) {
        return ResponseEntity.ok(
                customerService.search(query, active, hasActiveOrders, page, size, direction, sortBy));
    }

    /** The board's figures — whole-population counts, independent of the grid's filter. */
    @GetMapping("/stats")
    public ResponseEntity<CustomerStatsDto> stats() {
        return ResponseEntity.ok(customerService.stats());
    }

    /** For pickers: the active customers only, by name. */
    @GetMapping("/options")
    public ResponseEntity<List<CustomerOptionDto>> options() {
        return ResponseEntity.ok(customerService.options());
    }

    @GetMapping("/{id}")
    public ResponseEntity<CustomerDto> get(@PathVariable Long id) {
        return ResponseEntity.ok(customerService.get(id));
    }

    /**
     * The production orders made for this customer.
     *
     * <p>Searched, sorted and paged BY THE SERVER. {@code query} is one free-text
     * box over the order's code, name and note and over its line items — their
     * notes and their products' names and codes. Every order that matches
     * anywhere comes back, with the matching line items marked so the page can
     * say WHERE the words were found.
     *
     * @param query     free text; blank or absent means no search
     * @param sortBy    {@code orderDate} (default) or {@code creationDate}
     * @param direction {@code DESC} (default) — newest first
     * @param activeOnly true = only orders still in CREATED (the list's "aktivni")
     */
    @GetMapping("/{id}/production-orders")
    public ResponseEntity<Page<CustomerOrderRow>> productionOrders(
            @PathVariable Long id,
            @RequestParam(required = false) String query,
            @RequestParam(defaultValue = "false") boolean activeOnly,
            @RequestParam(defaultValue = "DESC") Sort.Direction direction,
            @RequestParam(defaultValue = "orderDate") String sortBy,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "25") int size
    ) {
        return ResponseEntity.ok(
                productionOrderService.getCustomerOrders(id, query, activeOnly, direction, sortBy, page, size));
    }

    /**
     * The sample orders made for this customer — the production-order list's
     * twin, same server-side search/sort/paging contract.
     *
     * @param sortBy {@code creationDate} (default) or {@code deadlineDate}
     */
    @GetMapping("/{id}/sample-orders")
    public ResponseEntity<Page<CustomerSampleOrderRow>> sampleOrders(
            @PathVariable Long id,
            @RequestParam(required = false) String query,
            @RequestParam(defaultValue = "DESC") Sort.Direction direction,
            @RequestParam(defaultValue = "creationDate") String sortBy,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "25") int size
    ) {
        return ResponseEntity.ok(
                sampleOrderService.getCustomerSampleOrders(id, query, direction, sortBy, page, size));
    }

    /** One customer's order figures, for the KPI row on their page. */
    @GetMapping("/{id}/stats")
    public ResponseEntity<CustomerDetailStatsDto> detailStats(@PathVariable Long id) {
        return ResponseEntity.ok(customerService.detailStats(id));
    }

    /** What this customer orders most — a handful of lines, summed at read time. */
    @GetMapping("/{id}/top-products")
    public ResponseEntity<List<CustomerTopProductRow>> topProducts(@PathVariable Long id) {
        return ResponseEntity.ok(customerService.topProducts(id));
    }

    /**
     * Everything this customer has ordered, one row per product — searched and
     * paged BY THE SERVER. {@code query} matches the product's name, code and
     * catalogue number.
     */
    @GetMapping("/{id}/product-totals")
    public ResponseEntity<Page<CustomerProductTotalRow>> productTotals(
            @PathVariable Long id,
            @RequestParam(required = false) String query,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "25") int size
    ) {
        return ResponseEntity.ok(customerService.productTotals(id, query, page, size));
    }

    /** One product's total for this customer, unfolded by variant. */
    @GetMapping("/{id}/product-totals/{productId}/variants")
    public ResponseEntity<List<CustomerVariantTotalRow>> variantTotals(
            @PathVariable Long id,
            @PathVariable Long productId
    ) {
        return ResponseEntity.ok(customerService.variantTotals(id, productId));
    }

    /**
     * Set or clear the GLOBAL list the order form preselects for this
     * customer. Its own endpoint, not a PATCH field — there null already
     * means "leave it", and this value has to be clearable.
     */
    @PutMapping("/{id}/default-mailing-list")
    public ResponseEntity<CustomerDto> setDefaultMailingList(
            @PathVariable Long id,
            @RequestBody SetDefaultMailingListRequest request
    ) {
        return ResponseEntity.ok(customerService.setDefaultMailingList(id, request));
    }

    @PatchMapping("/{id}")
    public ResponseEntity<CustomerDto> update(
            @PathVariable Long id,
            @Valid @RequestBody CustomerUpdateRequest request
    ) {
        return ResponseEntity.ok(customerService.update(id, request));
    }

    /**
     * Deactivate. Not a delete — the orders that name this customer keep naming
     * them, and the row has to be there for that to mean anything.
     */
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deactivate(@PathVariable Long id) {
        customerService.deactivate(id);
        return ResponseEntity.noContent().build();
    }

    /**
     * Archive, signed with the caller's re-typed password — the same signature
     * the catalogue archives ask for. The old bare DELETE stays for anything
     * still calling it; the screens use this.
     */
    @PostMapping("/{id}/archive")
    public ResponseEntity<Void> archive(
            @PathVariable Long id,
            @Valid @RequestBody ArchiveConfirmationRequest request,
            Authentication authentication
    ) {
        customerService.archive(id, request.getPassword(), authentication);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/{id}/restore")
    public ResponseEntity<Void> restore(@PathVariable Long id) {
        customerService.restore(id);
        return ResponseEntity.noContent().build();
    }

    /**
     * What stands in the way of deleting this customer — the dialog reads
     * this before asking anything. Empty blockers means it may be deleted.
     */
    @GetMapping("/{id}/delete-blockers")
    public ResponseEntity<CustomerDeletePreview> deleteBlockers(@PathVariable Long id) {
        return ResponseEntity.ok(customerDeletionService.preview(id));
    }

    /**
     * Delete outright — allowed only for a customer no order of any kind ever
     * named; everyone else is archived instead. {@code /permanent} because the
     * bare DELETE above already means "deactivate".
     */
    @DeleteMapping("/{id}/permanent")
    public ResponseEntity<Void> deletePermanently(@PathVariable Long id) {
        customerDeletionService.delete(id);
        return ResponseEntity.noContent().build();
    }
}
