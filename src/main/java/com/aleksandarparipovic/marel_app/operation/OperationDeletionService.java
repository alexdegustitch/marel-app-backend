package com.aleksandarparipovic.marel_app.operation;

import com.aleksandarparipovic.marel_app.auth.CurrentUserService;
import com.aleksandarparipovic.marel_app.common.ConflictException;
import com.aleksandarparipovic.marel_app.operation.dto.OperationDeletionDtos.OperationBulkResult;
import com.aleksandarparipovic.marel_app.operation.dto.OperationDeletionDtos.OperationDeletePreview;
import com.aleksandarparipovic.marel_app.operation.repository.OperationRepository;
import com.aleksandarparipovic.marel_app.user.User;
import com.aleksandarparipovic.marel_app.user.UserRepository;
import com.aleksandarparipovic.marel_app.common.WrongPasswordException;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

/**
 * Deleting an operation outright, and doing either thing to a whole selection.
 *
 * <p><b>Why delete at all, when archiving exists.</b> The two answer different
 * mistakes. An operation that WAS worked and is not worked any more is
 * archived: the kartoni, the norms and the payroll behind them still have to
 * name something, so the row stays and only leaves the live lists. An operation
 * somebody typed by mistake — wrong product, duplicated name, a test row — was
 * never worked by anyone, and archiving it would leave permanent litter in a
 * catalogue that is read by every picker in the application.
 *
 * <p><b>What makes it safe.</b> Deleting is refused the moment anything at all
 * recorded work against the operation. The database agrees: {@code work_logs},
 * {@code work_log_facts}, {@code monthly_scraps},
 * {@code product_manufacturing_time_operations} and
 * {@code production_order_scope_request_operations} all reference
 * {@code operations} without a cascade, so the guard below and the schema say
 * the same thing — the guard only says it in Serbian and before the attempt.
 *
 * <p><b>What goes with it.</b> The operation's own norm versions, their
 * activations and its variant binding are declared {@code ON DELETE CASCADE}:
 * they describe the operation and mean nothing without it. Its
 * {@code operations_history} rows are deleted here by hand, because that FK is
 * {@code RESTRICT} — they are the field-change log OF the deleted row, so there
 * is nothing left for them to be the history of. The audit trail is NOT lost:
 * {@code trg_audit_logs_operations} fires on DELETE too, and keeps the whole
 * old row with the actor who removed it.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class OperationDeletionService {

    private final OperationRepository operationRepository;
    private final OperationService operationService;
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final CurrentUserService currentUserService;
    private final EntityManager entityManager;
    private final com.aleksandarparipovic.marel_app.display_name.DisplayNameService displayNameService;

    /**
     * This same bean, as Spring hands it out.
     *
     * <p>Needed because {@link #deleteMany} must reach {@link #delete} THROUGH
     * the proxy. A plain {@code delete(id)} call from inside this class skips
     * the transaction interceptor entirely — the batch would then run with no
     * transaction at all, and the first native {@code executeUpdate} would
     * throw {@code TransactionRequiredException} on every item. An
     * {@code ObjectProvider} resolves late, so the self-reference is not a
     * circular dependency at construction time.
     */
    private final ObjectProvider<OperationDeletionService> self;

    // ── Reading before deciding ──────────────────────────────────────────────

    /**
     * Why this operation cannot be deleted, counted rather than guessed.
     *
     * <p>Open to everybody who may open the operation's page, like the archive
     * blockers: it says what IS, and the screen uses it to explain the disabled
     * button instead of letting somebody meet the refusal after confirming.
     */
    @Transactional(readOnly = true)
    public OperationDeletePreview preview(Long id) {
        Operation operation = require(id);
        List<String> blockers = new ArrayList<>();

        long workLogs = count("SELECT count(*) FROM work_logs WHERE operation_id = :id", id);
        if (workLogs > 0) {
            blockers.add(("Operacija je uneta na kartone (%d %s).")
                    .formatted(workLogs, unosa(workLogs)));
        }

        // A 1:1 projection of work_logs used by the reports. In practice it is
        // empty whenever work_logs is, but it holds its own foreign key, so a
        // leftover row would refuse the delete inside the transaction instead
        // of here — which is the one thing this method exists to prevent.
        long facts = count("SELECT count(*) FROM work_log_facts WHERE operation_id = :id", id);
        if (facts > 0 && workLogs == 0) {
            blockers.add(("Operacija ima izvedene podatke za izveštaje (%d %s).")
                    .formatted(facts, unosa(facts)));
        }

        long scraps = count("SELECT count(*) FROM monthly_scraps WHERE operation_id = :id", id);
        if (scraps > 0) {
            blockers.add(("Operacija ima unet mesečni škart (%d %s).")
                    .formatted(scraps, zapisa(scraps)));
        }

        long times = count("""
                SELECT count(*) FROM product_manufacturing_time_operations
                WHERE operation_id = :id
                """, id);
        if (times > 0) {
            blockers.add(("Operacija se koristi u vremenu izrade proizvoda (%d %s).")
                    .formatted(times, stavki(times)));
        }

        long scope = count("""
                SELECT count(*) FROM production_order_scope_request_operations
                WHERE operation_id = :id
                """, id);
        if (scope > 0) {
            blockers.add(("Operacija je u razradi naloga (%d %s).")
                    .formatted(scope, stavki(scope)));
        }

        // Not a database rule — a catalogue one. Members of a group share their
        // binding, units and step; pulling one out silently is exactly the kind
        // of edit the group was created to prevent.
        if (operation.getOperationGroup() != null) {
            blockers.add(("Operacija je član grupe „%s\" — prvo je izbacite iz grupe.")
                    .formatted(operation.getOperationGroup().getName()));
        }

        // V89: the FK refuses deleting a conditional somebody still triggers;
        // said here so the screen explains instead of surfacing a constraint.
        long triggeredBy = count(
                "SELECT count(*) FROM operation_dependencies WHERE required_operation_id = :id", id);
        if (triggeredBy > 0) {
            blockers.add(("Operacija je uslov drugim operacijama (%d) — prvo skinite zavisnosti.")
                    .formatted(triggeredBy));
        }

        long normVersions = count(
                "SELECT count(*) FROM operation_norm_versions WHERE operation_id = :id", id);

        // Automatic-entry rules (V84) are SETTINGS of this operation, not work:
        // the work they wrote is in work_logs and blocks above. A mistaken
        // basic operation that somebody also ticked as automatic must still be
        // deletable, so the rules go with it (the audit log keeps each row).
        long autoRules = count(
                "SELECT count(*) FROM employee_auto_operations WHERE operation_id = :id", id);

        return new OperationDeletePreview(blockers.isEmpty(), blockers, normVersions, autoRules);
    }

    // ── Deleting ─────────────────────────────────────────────────────────────

    /**
     * Delete one operation that nothing ever worked.
     *
     * <p>The guard is re-run here rather than trusted from the dialog: the
     * preview was read before the confirmation, and a karton could have been
     * entered in between.
     */
    @Transactional
    public void delete(Long id) {
        Operation operation = require(id);
        OperationDeletePreview preview = preview(id);

        if (!preview.deletable()) {
            /*
             * The blockers are facts; the way out is said once, here and on the
             * dialog, instead of being repeated inside every sentence.
             */
            throw new ConflictException(
                    "Operacija se ne može obrisati jer je korišćena: "
                            + String.join(" ", preview.blockers())
                            + " Arhivirajte je — unosi ostaju zabeleženi.");
        }

        String name = operation.getOpName();

        // RESTRICT, and the history of a row that no longer exists. The audit
        // log keeps the deletion itself, with the old row and the actor.
        entityManager.createNativeQuery("DELETE FROM operations_history WHERE operation_id = :id")
                .setParameter("id", id)
                .executeUpdate();
        // Its automatic-entry rules — settings, not work (see preview).
        entityManager.createNativeQuery("DELETE FROM employee_auto_operations WHERE operation_id = :id")
                .setParameter("id", id)
                .executeUpdate();
        // Every role's display names for it go with it; no FK does this (the id
        // is polymorphic), so the deletion cleans up behind itself.
        displayNameService.removeAllForEntities(
                com.aleksandarparipovic.marel_app.display_name.DisplayNameEntityType.OPERATION,
                java.util.List.of(id));
        operationRepository.delete(operation);
        operationRepository.flush();

        log.info("Operation {} (\"{}\") deleted by user {}",
                id, name, currentUserService.getCurrentUserId());
    }

    // ── A whole selection at once ────────────────────────────────────────────

    /**
     * Delete every ticked operation that may be deleted, and say what happened
     * to each one.
     *
     * <p>Deliberately NOT one transaction. Of twenty ticked operations the two
     * a karton already names should not take the other eighteen down with them,
     * and the screen can only explain a refusal it was told about. Each item
     * runs in its own transaction because {@link #delete} is reached through
     * the proxy (see {@link #self}).
     */
    public List<OperationBulkResult> deleteMany(List<Long> ids) {
        List<OperationBulkResult> results = new ArrayList<>();
        for (Long id : distinct(ids)) {
            String name = nameOf(id);
            try {
                self.getObject().delete(id);
                results.add(OperationBulkResult.ok(id, name));
            } catch (RuntimeException e) {
                results.add(OperationBulkResult.failed(id, name, reasonOf(e)));
            }
        }
        return results;
    }

    /**
     * Archive every ticked operation, with ONE password and ONE reason for the
     * whole selection.
     *
     * <p>The password is checked once, here, instead of once per operation:
     * hashing it twenty times is twenty times the work for the same single
     * decision. Each operation is then archived in its own transaction, with
     * the same rules a single archive obeys — a live nalog that still owes
     * pieces refuses that one operation and no other.
     */
    public List<OperationBulkResult> archiveMany(
            List<Long> ids, String password, String reason, Authentication authentication) {

        User user = userRepository.findByUsername(authentication.getName())
                .orElseThrow(() -> new EntityNotFoundException("Korisnik nije pronađen"));

        if (password == null || !passwordEncoder.matches(password, user.getPasswordHash())) {
            throw new WrongPasswordException("Wrong password");
        }
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("Razlog arhiviranja je obavezan");
        }

        List<OperationBulkResult> results = new ArrayList<>();
        for (Long id : distinct(ids)) {
            String name = nameOf(id);
            try {
                operationService.archiveVerified(id, reason, user);
                results.add(OperationBulkResult.ok(id, name));
            } catch (RuntimeException e) {
                results.add(OperationBulkResult.failed(id, name, reasonOf(e)));
            }
        }
        return results;
    }

    // ── Helpers ──────────────────────────────────────────────────────────────

    private Operation require(Long id) {
        return operationRepository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Operacija ne postoji: " + id));
    }

    private static List<Long> distinct(List<Long> ids) {
        return ids == null ? List.of() : ids.stream().filter(java.util.Objects::nonNull).distinct().toList();
    }

    /** The name is read BEFORE the attempt, so a refusal can still be labelled. */
    private String nameOf(Long id) {
        return operationRepository.findById(id).map(Operation::getOpName).orElse("—");
    }

    /** What the screen prints beside the operation that was refused. */
    private static String reasonOf(RuntimeException e) {
        String message = e.getMessage();
        return message == null || message.isBlank() ? "Došlo je do greške." : message;
    }

    private long count(String sql, Long id) {
        Number result = (Number) entityManager.createNativeQuery(sql)
                .setParameter("id", id)
                .getSingleResult();
        return result == null ? 0L : result.longValue();
    }

    private static String unosa(long n) {
        return pluralSr(n, "unos", "unosa", "unosa");
    }

    private static String zapisa(long n) {
        return pluralSr(n, "zapis", "zapisa", "zapisa");
    }

    private static String stavki(long n) {
        return pluralSr(n, "stavka", "stavke", "stavki");
    }

    /** 1 / 2-4 / 5+ — the three Serbian forms, by the last two digits. */
    private static String pluralSr(long n, String one, String few, String many) {
        long tens = Math.abs(n) % 100;
        long units = Math.abs(n) % 10;
        if (tens >= 11 && tens <= 14) {
            return many;
        }
        if (units == 1) {
            return one;
        }
        if (units >= 2 && units <= 4) {
            return few;
        }
        return many;
    }
}
