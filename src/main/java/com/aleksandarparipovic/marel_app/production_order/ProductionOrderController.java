package com.aleksandarparipovic.marel_app.production_order;

import com.aleksandarparipovic.marel_app.common.ArchiveConfirmationRequest;
import com.aleksandarparipovic.marel_app.production_order.dto.OrderCopySourceRow;
import com.aleksandarparipovic.marel_app.production_order.dto.ProductionOrderCardRow;
import com.aleksandarparipovic.marel_app.production_order.dto.ProductionOrderCreateRequest;
import com.aleksandarparipovic.marel_app.production_order.dto.ProductionOrderDetailDto;
import com.aleksandarparipovic.marel_app.production_order.dto.ProductionOrderOptionDto;
import com.aleksandarparipovic.marel_app.production_order.dto.ProductionOrderStatsDto;
import com.aleksandarparipovic.marel_app.production_order.dto.ProductionOrderUpdateRequest;
import com.aleksandarparipovic.marel_app.production_order.dto.UserOrderRow;
import com.aleksandarparipovic.marel_app.production_order.dto.UserOrderStatsDto;
import com.aleksandarparipovic.marel_app.search.SearchRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("api/production-orders")
@RequiredArgsConstructor
public class ProductionOrderController {

    private final ProductionOrderService productionOrderService;
    private final OrderMismatchService orderMismatchService;

    @PostMapping
    @PreAuthorize("hasAnyRole('commercial', 'admin', 'developer')")
    ResponseEntity<ProductionOrderDetailDto> create(@Valid @RequestBody ProductionOrderCreateRequest request) {
        return ResponseEntity.ok(productionOrderService.create(request));
    }

    @GetMapping("/active-production-orders")
    ResponseEntity<List<ProductionOrderOptionDto>> getAllActiveProductionOrders(){
        List<ProductionOrderOptionDto> productionOrderOptionDtos = productionOrderService.getAllActiveProductionOrders();
        return ResponseEntity.ok(productionOrderOptionDtos);
    }

    /**
     * The ids of the active orders that list {@code productId}, so the karton
     * order picker can float those orders to the top when a product is chosen
     * first — the mirror of "pick an order, its products first". A GET under
     * {@code /api/production-orders}, so the {@code PRODUCTION_ORDER_VIEW} rule
     * already guards it, exactly like the plain option list it reorders.
     */
    @GetMapping("/ids-by-product")
    ResponseEntity<List<Long>> getActiveOrderIdsForProduct(@RequestParam Long productId){
        return ResponseEntity.ok(productionOrderService.getActiveOrderIdsForProduct(productId));
    }

    @PostMapping("/search-all")
    ResponseEntity<Page<ProductionOrderCardRow>> searchAll(@RequestBody SearchRequest request) {
        return ResponseEntity.ok(productionOrderService.searchAll(request));
    }

    /**
     * The whole-population counts the list shows above itself — late, due soon,
     * without razrada, in progress. A GET under {@code /api/production-orders},
     * so the {@code PRODUCTION_ORDER_VIEW} rule already guards it; everyone who
     * may read the list may read its summary.
     */
    @GetMapping("/stats")
    ResponseEntity<ProductionOrderStatsDto> stats() {
        return ResponseEntity.ok(productionOrderService.stats());
    }

    /**
     * Past orders to copy line items out of — what "Kopiraj stavku" reads.
     *
     * <p>Searched, filtered, sorted and paged BY THE SERVER. {@code query} is one
     * box over everything an order is recognised by: its code, name and note, its
     * customer's name, code and tax id, and on its lines the product's name and
     * code, the description for the shop floor, the notes, and the quantity read
     * as text.
     *
     * <p>The three filters answer "which one was it" when the box cannot —
     * {@code userId} who wrote it, {@code customerId} who it was for, and
     * {@code createdFrom}/{@code createdTo} when it was created. The date span is
     * inclusive at both ends, so one day given twice means that day.
     *
     * <p>Written as a GET with plain parameters rather than through the shared
     * {@code SearchRequest}: this is a fixed question with five answers, and a
     * generic filter list would let a caller sort or filter by fields this screen
     * has no business reaching.
     */
    @GetMapping("/copy-sources")
    ResponseEntity<Page<OrderCopySourceRow>> copySources(
            @RequestParam(required = false) String query,
            @RequestParam(required = false) Long customerId,
            @RequestParam(required = false) Long userId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate createdFrom,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate createdTo,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        return ResponseEntity.ok(productionOrderService.searchCopySources(
                query, customerId, userId, createdFrom, createdTo, page, size));
    }

    /**
     * The orders one user WROTE — a commercial colleague's profile. Nested under
     * {@code /api/production-orders}, so the {@code PRODUCTION_ORDER_VIEW} rule
     * already guards it: a reader who may not see orders at all does not see them
     * on a profile either, and the profile hides the section rather than showing an
     * empty one.
     */
    @GetMapping("/by-user/{userId}")
    ResponseEntity<Page<UserOrderRow>> byUser(
            @PathVariable Long userId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "5") int size
    ) {
        return ResponseEntity.ok(productionOrderService.ordersByUser(userId, page, size));
    }

    /** The three figures over that user's orders: written in all, this month, still open. */
    @GetMapping("/by-user/{userId}/stats")
    ResponseEntity<UserOrderStatsDto> byUserStats(@PathVariable Long userId) {
        return ResponseEntity.ok(productionOrderService.orderStatsByUser(userId));
    }

    @GetMapping("/{id}")
    ResponseEntity<ProductionOrderDetailDto> getDetail(@PathVariable Long id) {
        return ResponseEntity.ok(productionOrderService.getDetail(id));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAnyRole('commercial', 'admin', 'developer')")
    ResponseEntity<ProductionOrderDetailDto> update(
            @PathVariable Long id, @Valid @RequestBody ProductionOrderUpdateRequest request
    ) {
        return ResponseEntity.ok(productionOrderService.update(id, request));
    }

    /**
     * Adds one line to an existing order (or grows a matching one) without
     * resending the whole form — see {@link ProductionOrderService#addLineItem}.
     * Same guard as every other order write.
     */
    @PostMapping("/{id}/line-items")
    @PreAuthorize("hasAnyRole('commercial', 'admin', 'developer')")
    ResponseEntity<ProductionOrderDetailDto> addLineItem(
            @PathVariable Long id,
            @Valid @RequestBody com.aleksandarparipovic.marel_app.production_order.dto.LineItemAddRequest request
    ) {
        return ResponseEntity.ok(productionOrderService.addLineItem(id, request));
    }

    /**
     * "Zamenska varijanta za ostatak" on one line — see
     * {@link ProductionOrderService#substituteLineItem}.
     */
    @PostMapping("/{id}/line-items/{lineItemId}/substitute")
    @PreAuthorize("hasAnyRole('commercial', 'admin', 'developer')")
    ResponseEntity<ProductionOrderDetailDto> substituteLineItem(
            @PathVariable Long id,
            @PathVariable Long lineItemId,
            @Valid @RequestBody com.aleksandarparipovic.marel_app.production_order.dto.LineItemSubstitutionRequest request
    ) {
        return ResponseEntity.ok(productionOrderService.substituteLineItem(id, lineItemId, request));
    }

    /**
     * The work logs behind one "van razrade" row of this order. A GET under
     * {@code /api/production-orders}, so {@code PRODUCTION_ORDER_VIEW} already
     * guards it like the progress it drills into.
     */
    @GetMapping("/{id}/out-of-scope-logs")
    ResponseEntity<List<com.aleksandarparipovic.marel_app.production_order.dto.OutOfScopeLogRow>> outOfScopeLogs(
            @PathVariable Long id,
            @RequestParam Long operationId
    ) {
        return ResponseEntity.ok(orderMismatchService.logsFor(id, operationId));
    }

    /**
     * Moves work logs recorded on this order onto the order they belong to —
     * see {@link OrderMismatchService#reassign}. An order write like any other,
     * so the same roles as the rest of the non-GET endpoints here.
     */
    @PostMapping("/{id}/out-of-scope/reassign")
    @PreAuthorize("hasAnyRole('commercial', 'admin', 'developer')")
    ResponseEntity<com.aleksandarparipovic.marel_app.production_order.dto.WorkReassignResult> reassignWork(
            @PathVariable Long id,
            @Valid @RequestBody com.aleksandarparipovic.marel_app.production_order.dto.WorkReassignRequest request
    ) {
        return ResponseEntity.ok(orderMismatchService.reassign(id, request));
    }

    @PatchMapping("/{id}/deliver")
    @PreAuthorize("hasAnyRole('commercial', 'admin', 'developer')")
    ResponseEntity<ProductionOrderDetailDto> markDelivered(@PathVariable Long id) {
        return ResponseEntity.ok(productionOrderService.markDelivered(id));
    }

    /**
     * Calls the order off, signed with the caller's re-typed password — the
     * same signature the catalogue archives ask for. Wrong password answers
     * {@code WRONG_PASSWORD} before anything is touched.
     */
    @PostMapping("/{id}/cancel")
    @PreAuthorize("hasAnyRole('commercial', 'admin', 'developer')")
    ResponseEntity<ProductionOrderDetailDto> cancel(
            @PathVariable Long id,
            @Valid @RequestBody ArchiveConfirmationRequest request,
            Authentication authentication
    ) {
        return ResponseEntity.ok(productionOrderService.cancel(id, request.getPassword(), authentication));
    }
}
