package com.aleksandarparipovic.marel_app.user;

import com.aleksandarparipovic.marel_app.account.AccountSessionRevoker;
import com.aleksandarparipovic.marel_app.auth.CurrentUserService;
import com.aleksandarparipovic.marel_app.common.ConflictException;
import com.aleksandarparipovic.marel_app.outbox.OutboxAggregateType;
import com.aleksandarparipovic.marel_app.outbox.OutboxEventPublisher;
import com.aleksandarparipovic.marel_app.outbox.OutboxEventType;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Archiving an account: its owner may no longer use the application, and
 * everything they ever recorded stays exactly where it is.
 *
 * <p>Who: the administrator, any account; anyone else, the accounts of their
 * own role ({@link UserManagementPolicy}); and everybody their OWN account,
 * from their own profile ({@link #archiveSelf}). Restoring follows the same
 * rule as archiving a colleague.
 *
 * <p>This is what is done with an account that left a trace
 * ({@link UserDeletionService} refuses to delete those). The owner is told by
 * e-mail ({@link OutboxEventType#USER_ACCOUNT_ARCHIVED}), because they can no
 * longer open the application to read it there.
 *
 * <p>Takes effect at once, not at the next sign-in: the status leaves ACTIVE,
 * which {@code JwtAuthenticationFilter} refuses on the very next request, and
 * every session is ended so no new token can be minted.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class UserArchiveService {

    public static final int REASON_MAX_LENGTH = 500;

    private final UserRepository userRepository;
    private final AccountSessionRevoker sessionRevoker;
    private final OutboxEventPublisher outboxEventPublisher;
    private final CurrentUserService currentUserService;
    private final UserManagementPolicy policy;
    private final org.springframework.security.crypto.password.PasswordEncoder passwordEncoder;

    /**
     * Archive a colleague's account: the administrator any, anyone else one of
     * their own role. Never one's own — that is {@link #archiveSelf}.
     */
    @Transactional
    public void archive(Long id, String reason) {
        User actor = policy.actor();
        User user = policy.requireMayManage(id,
                "Sopstveni nalog arhivirate na svom profilu (Moj profil → Podešavanja).");
        doArchive(user, actor, reason, false);
    }

    /**
     * Archive one's own account, from one's own profile. Signed with the
     * password when the account has one (a Google-only account has none to type).
     */
    @Transactional
    public void archiveSelf(String password) {
        User actor = policy.actor();
        if (actor.getPasswordHash() != null) {
            if (password == null || password.isBlank()) {
                throw new IllegalArgumentException("Lozinka je obavezna.");
            }
            if (!passwordEncoder.matches(password, actor.getPasswordHash())) {
                throw new com.aleksandarparipovic.marel_app.common.WrongPasswordException("Wrong password");
            }
        }
        doArchive(actor, actor, null, true);
    }

    private void doArchive(User user, User actor, String reason, boolean self) {
        Long id = user.getId();
        Long actorId = actor.getId();

        if (user.getAccountStatus() == UserAccountStatus.ARCHIVED) {
            throw new ConflictException("Nalog je već arhiviran.");
        }
        if (user.getAccountStatus() == UserAccountStatus.PENDING_APPROVAL) {
            throw new ConflictException(
                    "Nalog još čeka odobrenje. Odbijte registraciju umesto arhiviranja.");
        }
        if (user.getAccountStatus() == UserAccountStatus.DECLINED) {
            throw new ConflictException("Registracija ovog naloga je već odbijena — pristupa nema.");
        }
        policy.requireNotLastAdmin(user);

        String note = reason == null || reason.isBlank() ? null : reason.trim();
        if (note != null && note.length() > REASON_MAX_LENGTH) {
            throw new IllegalArgumentException(
                    "Obrazloženje može imati najviše " + REASON_MAX_LENGTH + " znakova.");
        }

        user.setAccountStatus(UserAccountStatus.ARCHIVED);
        user.setArchivedAt(OffsetDateTime.now());
        // Flushed BEFORE the sessions: ending them clears the persistence
        // context, and an unflushed status change would be lost with it.
        userRepository.saveAndFlush(user);

        // Read now, while the entities are managed; fan-out runs later on a worker.
        Map<String, Object> payload = new HashMap<>();
        payload.put("userId", user.getId());
        payload.put("username", user.getUsername());
        payload.put("fullName", user.getFullName());
        payload.put("emailAddress", user.getEmailAddress());
        payload.put("self", self);
        payload.put("actorName", actor.getFullName());
        if (note != null) {
            payload.put("reason", note);
        }

        sessionRevoker.endAllSessions(id, actorId, self ? "account archived by its owner" : "account archived");

        outboxEventPublisher.publish(
                OutboxEventType.USER_ACCOUNT_ARCHIVED,
                OutboxAggregateType.USER,
                id,
                payload
        );

        log.info("User {} archived by user {}", id, actorId);
    }

    /**
     * Back from the archive: the account may sign in again.
     *
     * <p>Only an archived or suspended account becomes ACTIVE. A declined or
     * pending one is not "restored" into access — those go through the
     * registration review, which is where that decision belongs.
     */
    @Transactional
    public void restore(Long id) {
        User user = policy.requireMayManage(id, "Sopstveni nalog ne možete vratiti iz arhive.");
        UserAccountStatus status = user.getAccountStatus();

        if (status == UserAccountStatus.ARCHIVED || status == UserAccountStatus.SUSPENDED) {
            user.setAccountStatus(UserAccountStatus.ACTIVE);
        } else if (status != UserAccountStatus.ACTIVE) {
            throw new ConflictException("Nalog nije arhiviran, pa nema šta da se vrati.");
        }
        // Also the older soft delete: ACTIVE with archived_at stamped.
        user.setArchivedAt(null);
        userRepository.save(user);
    }
}
