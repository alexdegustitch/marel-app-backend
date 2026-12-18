package com.aleksandarparipovic.marel_app.user;

import com.aleksandarparipovic.marel_app.auth.CurrentUserService;
import com.aleksandarparipovic.marel_app.common.ConflictException;
import com.aleksandarparipovic.marel_app.user.dto.UserDeletePreview;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityNotFoundException;
import jakarta.persistence.PersistenceException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Deleting an account outright — for one that never did anything, never for
 * one that did.
 *
 * <p><b>Who</b>: the administrator, any account; anyone else, the accounts of
 * their own role — never their own ({@link UserManagementPolicy}).
 *
 * <p><b>The rule</b> (owner, 2026-12-18). An account may be deleted ONLY when it
 * left no trace: it never saved anything (no row of {@code audit_logs} names it
 * as the actor — no karton, shift, order, product, operation, payroll entry,
 * nothing) and no business record points at it (it is nobody's shift
 * supervisor, no order's recipient, no mailing list's member, no request's
 * assignee …). An account with a trace is archived instead: access is refused
 * and every record it left stays readable.
 *
 * <p><b>Every reference counts, including future ones.</b> The references are
 * read from the database catalogue — every foreign key onto {@code users} —
 * rather than from a list kept here, so a table added next year is a blocker
 * the day it is created. Only {@link #OWN_DATA}, rows that belong to the account
 * itself and mean nothing without it, are left out; they go with it.
 *
 * <p><b>Two locks on the same door</b>, as with products. The counts are the
 * readable refusal; the schema is the hard one — every reference outside
 * {@link #OWN_DATA} is RESTRICT / NO ACTION (or SET NULL, which the count
 * still reports), so a karton opened between the check and the delete makes
 * the database refuse the statement and the transaction rolls back.
 *
 * <p><b>What goes with it:</b> sessions and refresh tokens, preferences, saved
 * views, notifications received, pending e-mail changes and the registration
 * request. The audit trail keeps the deleted account row and the deleted
 * registration request — both tables are audited on DELETE, with the
 * administrator as the actor. E-mails already sent to the account keep their
 * delivery record (the address stays; only the link to the account is cut).
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class UserDeletionService {

    /** {@code table.column} references that are the account's own data, deleted (or detached) with it. */
    static final Set<String> OWN_DATA = Set.of(
            "user_sessions.user_id",
            "refresh_tokens.user_id",
            "user_preferences.user_id",
            "user_table_preferences.user_id",
            "user_saved_views.user_id",
            "user_notifications.user_id",
            "notification_deliveries.recipient_user_id",
            "email_change_requests.user_id",
            "user_registration_requests.user_id",
            // Counted separately, as the account's own saves (see preview).
            "audit_logs.user_id"
    );

    /** References that are a role somebody gave the account rather than a table's general area. */
    private static final Map<String, String> ROLE_LABELS = Map.of(
            "work_shifts.supervisor_id", "Šef je u smenama",
            "production_order_recipients.user_id", "Primalac je proizvodnih naloga",
            "sample_order_recipients.user_id", "Primalac je naloga za uzorke",
            "mailing_list_members.user_id", "Član je mejling lista",
            "mailing_lists.owner_user_id", "Vlasnik je mejling lista",
            "mailing_list_access.user_id", "Ima pristup tuđim mejling listama",
            "manufacturing_time_requests.assigned_to", "Dodeljeni su mu zahtevi za vreme izrade",
            "production_order_scope_requests.assigned_to", "Dodeljeni su mu zahtevi za razradu",
            "admin_schedule_entries.user_id", "Ima stavke u rasporedu",
            "user_sessions.revoked_by", "Odjavljivao je druge korisnike"
    );

    private final UserRepository userRepository;
    private final EntityManager entityManager;
    private final CurrentUserService currentUserService;
    private final UserManagementPolicy policy;

    // ── Reading before deciding ──────────────────────────────────────────────

    /** Where this account left a trace; empty blockers means it may be deleted. */
    @Transactional(readOnly = true)
    public UserDeletePreview preview(Long id) {
        User target = require(id);
        User actor = policy.actor();
        List<String> blockers = new ArrayList<>();

        if (Objects.equals(id, actor.getId())) {
            blockers.add("Ne možete obrisati sopstveni nalog.");
        } else if (!UserManagementPolicy.mayManage(actor, target)) {
            throw new org.springframework.security.access.AccessDeniedException(
                    "Možete obrisati samo naloge svoje uloge.");
        }

        // area -> [saves, records]
        Map<String, long[]> areas = new LinkedHashMap<>();

        // ── What the account itself saved ──
        @SuppressWarnings("unchecked")
        List<Object[]> saves = entityManager.createNativeQuery("""
                SELECT t.table_name, count(*)
                FROM audit_logs l
                JOIN audit_tables t ON t.id = l.table_id
                WHERE l.user_id = :id
                GROUP BY t.table_name
                """)
                .setParameter("id", id)
                .getResultList();
        for (Object[] row : saves) {
            areas.computeIfAbsent(areaOf((String) row[0]), k -> new long[2])[0] += ((Number) row[1]).longValue();
        }

        // ── What points at it ──
        List<String> roles = new ArrayList<>();
        for (String[] ref : referencesToUsers()) {
            String table = ref[0];
            String column = ref[1];
            String key = table + "." + column;
            if (OWN_DATA.contains(key)) {
                continue;
            }

            // Sessions it ended for its OWN logins go with it; only other people's count.
            String extra = "user_sessions.revoked_by".equals(key) ? " AND user_id <> :id" : "";
            long count = count("SELECT count(*) FROM " + quote(table)
                    + " WHERE " + quote(column) + " = :id" + extra, id);
            if (count == 0) {
                continue;
            }

            String role = ROLE_LABELS.get(key);
            if (role != null) {
                roles.add("%s (%d).".formatted(role, count));
            } else {
                areas.computeIfAbsent(areaOf(table), k -> new long[2])[1] += count;
            }
        }

        areas.forEach((area, n) -> blockers.add(n[0] > 0
                ? "%s: %d %s.".formatted(area, n[0], izmena(n[0]))
                : "%s: %d %s.".formatted(area, n[1], zapisa(n[1]))));
        blockers.addAll(roles);

        return new UserDeletePreview(blockers.isEmpty(), List.copyOf(blockers));
    }

    // ── Deleting ─────────────────────────────────────────────────────────────

    /**
     * Delete one account that left no trace, with its own data.
     *
     * <p>The guard is re-run here rather than trusted from the dialog: the
     * account could have saved something after the preview was read.
     */
    @Transactional
    public void delete(Long id) {
        User user = require(id);

        // Serialises two deletes, or a delete and an archive, of one account.
        entityManager.createNativeQuery("SELECT id FROM users WHERE id = :id FOR UPDATE")
                .setParameter("id", id)
                .getResultList();

        UserDeletePreview preview = preview(id);
        if (!preview.deletable()) {
            throw new ConflictException(
                    "Korisnik se ne može obrisati jer je ostavio trag u sistemu: "
                            + String.join(" ", preview.blockers())
                            + " Arhivirajte ga — pristup mu se zabranjuje, a svi zapisi ostaju.");
        }

        String username = user.getUsername();
        // The managed instance is about to point at a row that no longer exists.
        entityManager.detach(user);

        try {
            exec("DELETE FROM refresh_tokens WHERE user_id = :id", id);
            exec("DELETE FROM user_sessions WHERE user_id = :id", id);
            exec("DELETE FROM user_notifications WHERE user_id = :id", id);
            // An in-app delivery IS the notification it received — it cannot
            // exist without the account (chk_notification_deliveries_target).
            exec("""
                    DELETE FROM notification_deliveries
                    WHERE recipient_user_id = :id AND channel = 'IN_APP'""", id);
            // The mail was sent; the record of it stays, addressed by e-mail only.
            exec("""
                    UPDATE notification_deliveries SET recipient_user_id = NULL
                    WHERE recipient_user_id = :id AND channel = 'EMAIL'""", id);
            exec("DELETE FROM email_change_requests WHERE user_id = :id", id);
            exec("DELETE FROM user_registration_requests WHERE user_id = :id", id);
            // Preferences, table preferences and saved views CASCADE.
            exec("DELETE FROM users WHERE id = :id", id);
        } catch (PersistenceException | DataIntegrityViolationException e) {
            // A trace slipped in after the check: the schema refused, nothing is
            // deleted (the transaction rolls back on this exception).
            log.warn("User {} delete refused by the database: {}", id, e.getMessage());
            throw new ConflictException(
                    "Korisnik se ne može obrisati jer je upravo ostavio trag u sistemu. Osvežite stranicu.");
        }

        log.info("User {} (\"{}\") deleted by user {}", id, username, currentUserService.getCurrentUserId());
    }

    // ── Helpers ──────────────────────────────────────────────────────────────

    /**
     * Every foreign key onto {@code users}, as (table, column). Read from the
     * catalogue so that a new table is counted without anybody remembering to.
     */
    private List<String[]> referencesToUsers() {
        @SuppressWarnings("unchecked")
        List<Object[]> rows = entityManager.createNativeQuery("""
                SELECT cl.relname, a.attname
                FROM pg_constraint c
                JOIN pg_class cl ON cl.oid = c.conrelid
                JOIN pg_attribute a ON a.attrelid = c.conrelid AND a.attnum = ANY (c.conkey)
                WHERE c.contype = 'f'
                  AND c.confrelid = 'users'::regclass
                ORDER BY cl.relname, a.attname
                """).getResultList();
        return rows.stream()
                .map(row -> new String[]{(String) row[0], (String) row[1]})
                .toList();
    }

    /** Which part of the application a table belongs to, in the words its users know. */
    static String areaOf(String table) {
        if (table.startsWith("manufacturing_time_request")
                || table.startsWith("production_order_scope_request")
                || table.startsWith("payroll_change_request")) {
            return "Zahtevi";
        }
        if (table.startsWith("production_order") || table.startsWith("order_")) {
            return "Proizvodni nalozi";
        }
        if (table.startsWith("sample_order")) {
            return "Nalozi za uzorke";
        }
        if (table.startsWith("work_shift") || table.startsWith("work_log")
                || table.startsWith("employee_shift_") || table.startsWith("employee_record")
                || table.equals("shifts") || table.equals("daily_reports")
                || table.equals("monthly_scraps") || table.equals("absence_records")) {
            return "Kartoni i smene";
        }
        if (table.startsWith("product") || table.startsWith("operation")
                || table.startsWith("variant_") || table.equals("display_name_overrides")
                || table.equals("images") || table.equals("files")) {
            return "Proizvodi i operacije";
        }
        if (table.startsWith("payroll") || table.startsWith("employee_payroll")
                || table.startsWith("bonus") || table.startsWith("compensation")
                || table.startsWith("work_code") || table.equals("employees_bonus_history")
                || table.equals("performance_marks") || table.equals("employee_auto_operations")) {
            return "Obračun";
        }
        if (table.startsWith("employee") || table.startsWith("department")) {
            return "Radnici";
        }
        if (table.startsWith("customer") || table.startsWith("mailing_list")) {
            return "Kupci i mejling liste";
        }
        if (table.equals("users") || table.equals("user_registration_requests")) {
            return "Korisnički nalozi";
        }
        return "Podešavanja i ostalo";
    }

    private User require(Long id) {
        return userRepository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Korisnik ne postoji: " + id));
    }

    private void exec(String sql, Long id) {
        entityManager.createNativeQuery(sql).setParameter("id", id).executeUpdate();
    }

    private long count(String sql, Long id) {
        Number result = (Number) entityManager.createNativeQuery(sql)
                .setParameter("id", id)
                .getSingleResult();
        return result == null ? 0L : result.longValue();
    }

    /** Catalogue names only, never user input — quoted all the same. */
    private static String quote(String identifier) {
        return '"' + identifier.replace("\"", "\"\"") + '"';
    }

    static String izmena(long n) {
        return pluralSr(n, "izmena", "izmene", "izmena");
    }

    static String zapisa(long n) {
        return pluralSr(n, "zapis", "zapisa", "zapisa");
    }

    private static String pluralSr(long n, String one, String few, String many) {
        long mod100 = n % 100;
        long mod10 = n % 10;
        if (mod10 == 1 && mod100 != 11) return one;
        if (mod10 >= 2 && mod10 <= 4 && (mod100 < 12 || mod100 > 14)) return few;
        return many;
    }
}
