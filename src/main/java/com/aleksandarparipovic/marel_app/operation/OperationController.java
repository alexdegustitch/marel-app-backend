package com.aleksandarparipovic.marel_app.operation;

import com.aleksandarparipovic.marel_app.operation.dto.*;
import com.aleksandarparipovic.marel_app.product.dto.ProductSampleOrderRow;
import com.aleksandarparipovic.marel_app.search.SearchRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.SearchResult;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/operations")
@RequiredArgsConstructor
public class OperationController {

    private final OperationService operationService;
    private final OperationDetailService operationDetailService;
    private final OperationDeletionService operationDeletionService;

    @PostMapping("/search-all")
    public Page<OperationWithProductInfoRow> searchAll(@RequestBody SearchRequest searchRequest){
        return operationService.searchAll(searchRequest);
    }

    /** The operations board's KPI figures — one request for the whole page. */
    @GetMapping("/stats")
    public ResponseEntity<OperationStatsRow> getStats() {
        return ResponseEntity.ok(operationService.getStats());
    }

    /**
     * Copy existing operations onto a product — the product page's "add from
     * catalogue" and "take over another product's operations" flows. Names the
     * target already carries are skipped, not refused; the result says which.
     */
    @PostMapping("/copy-to-product")
    public ResponseEntity<CopyOperationsResult> copyToProduct(
            @Valid @RequestBody CopyOperationsRequest request
    ) {
        return ResponseEntity.ok(operationService.copyOperationsToProduct(request));
    }

    /**
     * Copy a product type's TEMPLATE operations onto a product — the "preuzmi
     * operacije tipa" flow. The copies are independent from that moment on; names
     * the target already carries are skipped, not refused.
     */
    @PostMapping("/copy-from-type")
    public ResponseEntity<CopyOperationsResult> copyFromType(
            @Valid @RequestBody CopyTypeOperationsRequest request
    ) {
        return ResponseEntity.ok(operationService.copyTypeOperationsToProduct(request));
    }

    /**
     * The standalone (osnovne) operations a karton row may pick from — no
     * product, no order; bolovanje, godišnji odmor and the like. Dated the
     * same way as the per-product options.
     */
    @GetMapping("/standalone-options")
    public ResponseEntity<List<OperationBasicInfoDto>> getStandaloneOptions(
            @RequestParam LocalDate date
    ) {
        return ResponseEntity.ok(operationService.getStandaloneOperations(date));
    }

    @GetMapping("/active-operations-for-product/id={id}&date={date}")
    public ResponseEntity<List<OperationBasicInfoDto>> getAllOperationsForProduct(
            @PathVariable Long id,
            @PathVariable LocalDate date,
            @RequestParam(required = false) Long attributeOptionId
    ){
        List<OperationBasicInfoDto> operationBasicInfoDtos =
                operationService.getAllOperationsForProduct(id, date, attributeOptionId);
        return ResponseEntity.ok(operationBasicInfoDtos);
    }

    /**
     * V77 — two optional filters over the same list. {@code variantId}: only
     * the operations that apply to that variant (unbound + its values).
     * {@code attributeOptionId}: the karton filter — unbound + bound to that
     * one value. Neither: everything except operations bound to a value no
     * live variant carries.
     */
    @GetMapping("/operations-for-product/id={id}&date={date}")
    public ResponseEntity<List<OperationDto>> getAllOperationsForProductDto(
            @PathVariable Long id,
            @PathVariable LocalDate date,
            @RequestParam(required = false) Long variantId,
            @RequestParam(required = false) Long attributeOptionId,
            // Vreme izrade (2026-12-09): chosen attribute values (compatibility
            // filter) and "every live operation" when nothing is chosen.
            @RequestParam(required = false) List<Long> optionIds,
            @RequestParam(defaultValue = "false") boolean all
    ){
        return ResponseEntity.ok(operationService.getAllOperationsForProductDto(
                id, date, variantId, attributeOptionId, optionIds, all));
    }

    /**
     * Sets or clears the binding — the attribute values the operation exists
     * for (at most one per attribute, AND). On a group member it changes every
     * member, because members share the binding set by invariant.
     */
    @PutMapping("/{id}/binding")
    public ResponseEntity<Void> setBinding(
            @PathVariable Long id,
            @RequestBody OperationBindingRequest request
    ){
        operationService.setBinding(id, request.resolvedOptionIds());
        return ResponseEntity.noContent().build();
    }

    /**
     * Obe strane zavisnosti jedne operacije (V89): čiji je uslov („zahteva pre
     * sebe") i od koga sama zavisi („ide samo uz").
     */
    @GetMapping("/{id}/dependencies")
    public ResponseEntity<com.aleksandarparipovic.marel_app.operation.dto.OperationDependenciesDto> getDependencies(
            @PathVariable Long id
    ){
        return ResponseEntity.ok(operationService.getDependencies(id));
    }

    /**
     * Postavlja okidače USLOVNE operacije — cela lista odjednom, kao binding.
     * Prazna lista vraća operaciju u običnu.
     */
    @PutMapping("/{id}/dependencies")
    public ResponseEntity<Void> setDependencies(
            @PathVariable Long id,
            @RequestBody com.aleksandarparipovic.marel_app.operation.dto.OperationDependenciesRequest request
    ){
        operationService.setDependencies(id, request.resolvedTriggerIds(), request.resolvedTriggerGroupIds());
        return ResponseEntity.noContent().build();
    }

    /**
     * The operations a full-day absence is drawn with, by category CODE.
     *
     * <p>Declared before {@code /{id}} so the literal path is not read as an id.
     * Spring prefers the exact match either way; the order says so to the reader.
     */
    @GetMapping("/by-category")
    public ResponseEntity<List<AbsenceOperationDto>> getOperationsByCategoryNo(
            @RequestParam String categoryNo
    ){
        return ResponseEntity.ok(operationService.getActiveOperationsByCategoryNo(categoryNo));
    }

    @GetMapping("/{id}")
    public ResponseEntity<OperationWithProductNameDto> getOperation(@PathVariable Long id){
        OperationWithProductNameDto operation= operationService.getOperation(id);
        return ResponseEntity.ok(operation);
    }

    @PutMapping("/{id}")
    public ResponseEntity<OperationWithProductInfoRow> updateOperation(@PathVariable Long id, @RequestBody @Valid OperationUpdateRequest request){
        OperationWithProductInfoRow operation = operationService.updateOperation(id,   request);
        return ResponseEntity.ok(operation);
    }

    @PatchMapping("/{id}/archive")
    public ResponseEntity<Void> archiveOperation(
            @PathVariable Long id,
            @RequestBody OperationArchiveRequest request,
            Authentication authentication
    ) {
        operationService.archiveOperation(id, request.password(), request.reason(), authentication);
        return ResponseEntity.noContent().build();
    }

    /** What stands in the way of archiving — empty list means it may be archived. */
    @GetMapping("/{id}/archive-blockers")
    public ResponseEntity<List<String>> getArchiveBlockers(@PathVariable Long id) {
        return ResponseEntity.ok(operationDetailService.getArchiveBlockers(id));
    }

    /** Brings a manually archived operation back; refused while its product is archived. */
    @PutMapping("/{id}/restore")
    public ResponseEntity<Void> restoreOperation(@PathVariable Long id) {
        operationService.restoreOperation(id);
        return ResponseEntity.noContent().build();
    }

    /**
     * What stands in the way of DELETING — a different question from archiving.
     * Archiving asks "does anybody still owe work on it"; this asks "did
     * anybody ever record work against it", which is what makes a row
     * removable at all.
     */
    @GetMapping("/{id}/delete-blockers")
    public ResponseEntity<OperationDeletionDtos.OperationDeletePreview> getDeleteBlockers(
            @PathVariable Long id
    ) {
        return ResponseEntity.ok(operationDeletionService.preview(id));
    }

    /** Removes an operation nothing ever worked — the mistyped row, not a retired one. */
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteOperation(@PathVariable Long id) {
        operationDeletionService.delete(id);
        return ResponseEntity.noContent().build();
    }

    /**
     * Archive a whole selection: one password and one reason for all of them.
     * The answer says what happened to EACH one — a batch is not all-or-nothing.
     */
    @PostMapping("/bulk-archive")
    public ResponseEntity<List<OperationDeletionDtos.OperationBulkResult>> bulkArchive(
            @RequestBody @Valid OperationDeletionDtos.OperationBulkArchiveRequest request,
            Authentication authentication
    ) {
        return ResponseEntity.ok(operationDeletionService.archiveMany(
                request.ids(), request.password(), request.reason(), authentication));
    }

    /** Delete a whole selection; same per-item answer, no password. */
    @PostMapping("/bulk-delete")
    public ResponseEntity<List<OperationDeletionDtos.OperationBulkResult>> bulkDelete(
            @RequestBody @Valid OperationDeletionDtos.OperationBulkDeleteRequest request
    ) {
        return ResponseEntity.ok(operationDeletionService.deleteMany(request.ids()));
    }

    @PatchMapping("/{id}/name")
    public ResponseEntity<Void> renameOperation(
            @PathVariable Long id,
            @RequestBody @Valid OperationRenameRequest request
    ) {
        operationService.renameOperation(id, request.operationName());
        return ResponseEntity.noContent().build();
    }

    @PatchMapping("/{id}/work-code-category")
    public ResponseEntity<Void> changeWorkCodeCategory(
            @PathVariable Long id,
            @RequestBody OperationCategoryChangeRequest request
    ) {
        operationService.changeWorkCodeCategory(id, request.workCodeCategoryId());
        return ResponseEntity.noContent().build();
    }

    @PatchMapping("/{id}/units-per-product")
    public ResponseEntity<Void> changeUnitsPerProduct(
            @PathVariable Long id,
            @RequestBody OperationUnitsChangeRequest request
    ) {
        operationService.changeUnitsPerProduct(id, request.unitsPerProduct());
        return ResponseEntity.noContent().build();
    }

    /**
     * V77 — the whole execution order of one product's operations in ONE
     * transaction: what the "Redosled izrade" drag-and-drop saves.
     */
    @PutMapping("/steps")
    public ResponseEntity<Void> reorderSteps(@RequestBody @Valid OperationStepsRequest request) {
        operationService.reorderSteps(request);
        return ResponseEntity.noContent().build();
    }

    /** V77 — the step ("korak") alone, for the product page's inline edit. */
    @PatchMapping("/{id}/sort-order")
    public ResponseEntity<Void> changeSortOrder(
            @PathVariable Long id,
            @RequestBody OperationSortOrderChangeRequest request
    ) {
        operationService.changeSortOrder(id, request.sortOrder());
        return ResponseEntity.noContent().build();
    }

    /**
     * The recorded category and units-per-product changes, newest first — read
     * from the operations_history trigger log, so it covers edits made anywhere,
     * not only on this page.
     */
    @GetMapping("/{id}/field-history")
    public ResponseEntity<List<OperationFieldChangeDto>> getFieldHistory(@PathVariable Long id) {
        return ResponseEntity.ok(operationDetailService.getFieldHistory(id));
    }

    // ── The operation detail page ───────────────────────────────────────────

    /**
     * The norm history. Archived norms are left out unless asked for — they are
     * still history, so the screen offers them behind a switch.
     */
    @GetMapping("/{id}/norm-versions")
    public ResponseEntity<List<OperationNormVersionDto>> getNormHistory(
            @PathVariable Long id,
            @RequestParam(defaultValue = "false") boolean includeArchived
    ) {
        return ResponseEntity.ok(operationDetailService.getNormHistory(id, includeArchived));
    }

    /** Which norm the operation worked to, and since when — the whole chronology. */
    @GetMapping("/{id}/norm-activations")
    public ResponseEntity<List<OperationNormActivationDto>> getNormActivations(@PathVariable Long id) {
        return ResponseEntity.ok(operationDetailService.getNormActivations(id));
    }

    @PostMapping("/{id}/norm-versions")
    public ResponseEntity<OperationNormVersionDto> addNorm(
            @PathVariable Long id,
            @RequestBody OperationNormVersionCreateRequest request,
            Authentication authentication
    ) {
        return ResponseEntity.ok(operationDetailService.addNorm(id, request, authentication));
    }

    /** Edits the norm in force. Older versions are history and stay untouched. */
    @PutMapping("/{id}/norm-versions/{versionId}")
    public ResponseEntity<OperationNormVersionDto> updateNorm(
            @PathVariable Long id,
            @PathVariable Long versionId,
            @RequestBody OperationNormVersionCreateRequest request,
            Authentication authentication
    ) {
        return ResponseEntity.ok(operationDetailService.updateNorm(id, versionId, request, authentication));
    }

    /**
     * Puts a norm from the history back in force — an archived one included,
     * which un-archives it.
     */
    @PostMapping("/{id}/norm-versions/{versionId}/activate")
    public ResponseEntity<OperationNormVersionDto> activateNorm(
            @PathVariable Long id,
            @PathVariable Long versionId,
            @RequestBody(required = false) OperationNormActivationRequest request,
            Authentication authentication
    ) {
        return ResponseEntity.ok(operationDetailService.activateNorm(
                id, versionId, request == null ? null : request.reason(), authentication));
    }

    /** Archives the norm in force; the one that applies next takes over. */
    @DeleteMapping("/{id}/norm-versions/{versionId}")
    public ResponseEntity<Void> archiveNorm(
            @PathVariable Long id,
            @PathVariable Long versionId,
            Authentication authentication
    ) {
        operationDetailService.archiveNorm(id, versionId, authentication);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/norm-versions/{versionId}/verify")
    public ResponseEntity<OperationNormVersionDto> verifyNorm(
            @PathVariable Long id,
            @PathVariable Long versionId,
            Authentication authentication
    ) {
        return ResponseEntity.ok(operationDetailService.verifyNorm(id, versionId, authentication));
    }

    /**
     * One PAGE of the production orders this operation is worked for. Search,
     * sort and paging all resolve on the server — the screen never filters rows
     * itself, so an operation on a thousand orders ships ten rows at a time.
     */
    @GetMapping("/{id}/production-orders")
    public ResponseEntity<Page<OperationOrderUsageRow>> getProductionOrders(
            @PathVariable Long id,
            @RequestParam(required = false) String query,
            @RequestParam(required = false) String sortBy,
            @RequestParam(required = false) String direction,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(defaultValue = "false") boolean activeOnly
    ) {
        return ResponseEntity.ok(operationDetailService.getProductionOrders(
                id, query, sortBy, direction, page, size, activeOnly));
    }

    /** One PAGE of the sample orders the operation's product appears on. */
    @GetMapping("/{id}/sample-orders")
    public ResponseEntity<Page<ProductSampleOrderRow>> getSampleOrders(
            @PathVariable Long id,
            @RequestParam(required = false) String query,
            @RequestParam(required = false) String sortBy,
            @RequestParam(required = false) String direction,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(defaultValue = "false") boolean activeOnly
    ) {
        return ResponseEntity.ok(operationDetailService.getSampleOrders(
                id, query, sortBy, direction, page, size, activeOnly));
    }

    @GetMapping("/{id}/work-logs")
    public ResponseEntity<List<OperationWorkLogRow>> getRecentWorkLogs(
            @PathVariable Long id,
            @RequestParam(defaultValue = "10") int limit
    ) {
        return ResponseEntity.ok(operationDetailService.getRecentWorkLogs(id, limit));
    }

    /** How many distinct orders (not lines) carry the operation's product — active and all. */
    @GetMapping("/{id}/order-counts")
    public ResponseEntity<com.aleksandarparipovic.marel_app.operation.dto.OperationOrderCountsDto> getOrderCounts(
            @PathVariable Long id
    ) {
        return ResponseEntity.ok(operationDetailService.getOrderCounts(id));
    }

    /** How much was done today, yesterday, in 7 / 30 days, 6 months, a year and ever. */
    @GetMapping("/{id}/output-summary")
    public ResponseEntity<com.aleksandarparipovic.marel_app.operation.dto.OperationOutputSummaryDto> getOutputSummary(
            @PathVariable Long id
    ) {
        return ResponseEntity.ok(operationDetailService.getOutputSummary(id));
    }

    @GetMapping("/{id}/output")
    public ResponseEntity<List<OperationOutputPointDto>> getMonthlyOutput(
            @PathVariable Long id,
            @RequestParam(defaultValue = "12") int months
    ) {
        return ResponseEntity.ok(operationDetailService.getMonthlyOutput(id, months));
    }


    @PostMapping
    public ResponseEntity<OperationWithProductInfoRow> create(@RequestBody @Valid OperationCreateRequest request){
        OperationWithProductInfoRow created = operationService.create(request);
        URI location = URI.create("/operations/" + created.getOperationId());

        return ResponseEntity
                .created(location)
                .body(created);
    }
}
