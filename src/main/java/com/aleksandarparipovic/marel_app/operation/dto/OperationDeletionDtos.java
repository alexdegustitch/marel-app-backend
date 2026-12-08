package com.aleksandarparipovic.marel_app.operation.dto;

import jakarta.validation.constraints.NotEmpty;

import java.util.List;

/**
 * Deleting an operation outright, and doing either thing to many at once.
 *
 * <p>Archiving and deleting answer two different mistakes. An operation that
 * WAS used and is not used any more is archived — the work logged against it
 * still has to name something. An operation that was entered by mistake and
 * never used anywhere is deleted, because keeping a row nobody ever worked is
 * noise in every picker in the application.
 */
public final class OperationDeletionDtos {

    private OperationDeletionDtos() {
    }

    /**
     * What stands in the way of deleting one operation, said before the dialog
     * asks anything.
     *
     * @param deletable    true when {@code blockers} is empty
     * @param blockers     one sentence per reason, in Serbian, ready to print
     * @param normVersions how many recorded norms would go with it — nothing
     *                     stands in the way of that, but the dialog says it out
     *                     loud so nobody learns it afterwards
     * @param autoRules    automatic-entry rules (V84) that go with it — settings
     *                     of the operation, not work; the work they wrote is in
     *                     work_logs and blocks
     */
    public record OperationDeletePreview(
            boolean deletable,
            List<String> blockers,
            long normVersions,
            long autoRules
    ) {
    }

    /** The ids the selection bar ticked, plus the signature archiving asks for. */
    public record OperationBulkArchiveRequest(
            @NotEmpty(message = "Nije označena nijedna operacija.") List<Long> ids,
            String password,
            String reason
    ) {
    }

    /** The ids the selection bar ticked. Deleting asks for no password. */
    public record OperationBulkDeleteRequest(
            @NotEmpty(message = "Nije označena nijedna operacija.") List<Long> ids
    ) {
    }

    /**
     * What happened to ONE operation of a batch.
     *
     * <p>A batch is not all-or-nothing on purpose: of twenty ticked operations,
     * the three a nalog still owes should not stop the other seventeen. The
     * screen lists the refusals with their reasons afterwards.
     */
    public record OperationBulkResult(
            Long operationId,
            String operationName,
            boolean ok,
            String error
    ) {
        public static OperationBulkResult ok(Long id, String name) {
            return new OperationBulkResult(id, name, true, null);
        }

        public static OperationBulkResult failed(Long id, String name, String error) {
            return new OperationBulkResult(id, name, false, error);
        }
    }
}
