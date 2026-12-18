package com.aleksandarparipovic.marel_app;

import com.aleksandarparipovic.marel_app.auth.CustomUserDetails;
import com.aleksandarparipovic.marel_app.common.ConflictException;
import com.aleksandarparipovic.marel_app.role.Role;
import com.aleksandarparipovic.marel_app.role.RoleRepository;
import com.aleksandarparipovic.marel_app.support.AbstractIntegrationTest;
import com.aleksandarparipovic.marel_app.user.User;
import com.aleksandarparipovic.marel_app.user.UserAccountStatus;
import com.aleksandarparipovic.marel_app.user.UserArchiveService;
import com.aleksandarparipovic.marel_app.user.UserDeletionService;
import com.aleksandarparipovic.marel_app.user.UserRepository;
import com.aleksandarparipovic.marel_app.user.dto.UserDeletePreview;
import com.aleksandarparipovic.marel_app.common.WrongPasswordException;
import jakarta.persistence.EntityManager;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.annotation.Transactional;

import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * An administrator removes an account (owner, 2026-12-18): DELETED when it left
 * no trace at all, otherwise ARCHIVED — access refused, the owner told by
 * e-mail, every record kept.
 */
@Transactional
class UserDeleteOrArchiveIT extends AbstractIntegrationTest {

    private static final AtomicInteger COUNTER = new AtomicInteger();

    @Autowired private UserDeletionService deletionService;
    @Autowired private UserArchiveService archiveService;
    @Autowired private UserRepository userRepository;
    @Autowired private RoleRepository roleRepository;
    @Autowired private EntityManager entityManager;
    @Autowired private PasswordEncoder passwordEncoder;

    @AfterEach
    void clearAuth() {
        SecurityContextHolder.clearContext();
    }

    // ── Delete ───────────────────────────────────────────────────────────────

    @Test
    @DisplayName("an account with no trace is deleted with its own data; sent mail keeps its record")
    void untracedAccountIsDeleted() {
        User admin = newUser("admin");
        User target = newUser("fresh");
        Long id = target.getId();

        // Its own data — none of it is a trace.
        sql("""
                INSERT INTO user_sessions (user_id, family_id, expires_at)
                VALUES (:id, 'it-family-' || :id, now() + interval '1 day')""", id);
        sql("""
                INSERT INTO user_registration_requests (user_id, status)
                VALUES (:id, 'PENDING')""", id);
        Long eventId = scalar("""
                INSERT INTO notification_events (type, entity_type, entity_id, title, message)
                VALUES ('USER_REGISTRATION_APPROVED', 'USER_REGISTRATION_REQUEST', :id, 'IT', 'IT')
                RETURNING id""", id);
        sql("INSERT INTO user_notifications (notification_event_id, user_id) VALUES (" + eventId + ", :id)", id);
        sql("""
                INSERT INTO notification_deliveries (notification_event_id, channel, recipient_user_id, recipient_email)
                VALUES (""" + eventId + ", 'EMAIL', :id, 'it-fresh@example.rs')", id);
        sql("""
                INSERT INTO notification_deliveries (notification_event_id, channel, recipient_user_id)
                VALUES (""" + eventId + ", 'IN_APP', :id)", id);
        entityManager.flush();
        entityManager.clear();

        signedInAs(admin);
        UserDeletePreview preview = deletionService.preview(id);
        assertThat(preview.blockers()).isEmpty();
        assertThat(preview.deletable()).isTrue();

        deletionService.delete(id);
        entityManager.flush();
        entityManager.clear();

        assertThat(userRepository.findById(id)).isEmpty();
        assertThat(count("SELECT count(*) FROM user_sessions WHERE user_id = :id", id)).isZero();
        assertThat(count("SELECT count(*) FROM user_registration_requests WHERE user_id = :id", id)).isZero();
        assertThat(count("SELECT count(*) FROM user_notifications WHERE user_id = :id", id)).isZero();
        assertThat(count("""
                SELECT count(*) FROM notification_deliveries
                WHERE notification_event_id = :id AND channel = 'IN_APP'""", eventId)).isZero();
        assertThat(count("""
                SELECT count(*) FROM notification_deliveries
                WHERE notification_event_id = :id AND recipient_user_id IS NULL
                  AND recipient_email = 'it-fresh@example.rs'""", eventId)).isEqualTo(1);
    }

    @Test
    @DisplayName("an account that saved anything at all is refused, with the area named, and stays")
    void anySaveRefuses() {
        User admin = newUser("admin");
        User target = newUser("worked");
        Long id = target.getId();

        // One save of the target's: the audit trigger records them as its actor.
        sql("SELECT set_config('app.user_id', CAST(:id AS text), true)", id);
        sql("UPDATE users SET display_name = 'IT' WHERE id = " + admin.getId(), id);
        entityManager.flush();
        entityManager.clear();

        signedInAs(admin);
        UserDeletePreview preview = deletionService.preview(id);
        assertThat(preview.deletable()).isFalse();
        assertThat(preview.blockers()).anyMatch(b -> b.startsWith("Korisnički nalozi: 1 izmena"));

        assertThatThrownBy(() -> deletionService.delete(id))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("Arhivirajte ga");
        assertThat(count("SELECT count(*) FROM users WHERE id = :id", id)).isEqualTo(1);
    }

    @Test
    @DisplayName("a reference somebody else made (member of a mailing list) is a trace too")
    void referenceRefuses() {
        User admin = newUser("admin");
        User target = newUser("member");
        Long id = target.getId();
        Long listId = scalar("""
                INSERT INTO mailing_lists (name, owner_user_id)
                VALUES ('IT lista', """ + admin.getId() + ") RETURNING id", id);
        sql("""
                INSERT INTO mailing_list_members (mailing_list_id, user_id, created_by)
                VALUES (""" + listId + ", :id, " + admin.getId() + ")", id);
        entityManager.flush();
        entityManager.clear();

        signedInAs(admin);
        assertThat(deletionService.preview(id).blockers())
                .containsExactly("Član je mejling lista (1).");
    }

    @Test
    @DisplayName("nobody deletes their own account")
    void selfIsRefused() {
        User admin = newUser("admin");
        signedInAs(admin);

        assertThat(deletionService.preview(admin.getId()).blockers())
                .contains("Ne možete obrisati sopstveni nalog.");
        assertThatThrownBy(() -> deletionService.delete(admin.getId()))
                .isInstanceOf(ConflictException.class);
    }

    // ── Archive ──────────────────────────────────────────────────────────────

    @Test
    @DisplayName("archiving refuses access at once, ends every session and queues the e-mail with the reason")
    void archiveEndsAccessAndTellsTheOwner() {
        User admin = newUser("admin");
        User target = newUser("leaving");
        Long id = target.getId();
        sql("""
                INSERT INTO user_sessions (user_id, family_id, expires_at)
                VALUES (:id, 'it-arch-' || :id, now() + interval '1 day')""", id);
        entityManager.flush();
        entityManager.clear();

        signedInAs(admin);
        archiveService.archive(id, "  Prestanak saradnje  ");
        entityManager.flush();
        entityManager.clear();

        User archived = userRepository.findById(id).orElseThrow();
        assertThat(archived.getAccountStatus()).isEqualTo(UserAccountStatus.ARCHIVED);
        assertThat(archived.getActive()).isFalse();
        assertThat(archived.getArchivedAt()).isNotNull();
        assertThat(count("""
                SELECT count(*) FROM user_sessions
                WHERE user_id = :id AND revoked_at IS NULL""", id)).isZero();
        assertThat(count("""
                SELECT count(*) FROM outbox_events
                WHERE event_type = 'USER_ACCOUNT_ARCHIVED' AND aggregate_type = 'USER'
                  AND aggregate_id = :id AND payload ->> 'reason' = 'Prestanak saradnje'""", id))
                .isEqualTo(1);

        assertThatThrownBy(() -> archiveService.archive(id, null))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("već arhiviran");

        archiveService.restore(id);
        entityManager.flush();
        entityManager.clear();

        User restored = userRepository.findById(id).orElseThrow();
        assertThat(restored.getAccountStatus()).isEqualTo(UserAccountStatus.ACTIVE);
        assertThat(restored.getArchivedAt()).isNull();
    }

    @Test
    @DisplayName("nobody archives their own account, and a pending one is declined instead")
    void archiveGuards() {
        User admin = newUser("admin");
        User pending = newUser("pending");
        sql("UPDATE users SET account_status = 'PENDING_APPROVAL' WHERE id = :id", pending.getId());
        entityManager.flush();
        entityManager.clear();

        signedInAs(admin);
        assertThatThrownBy(() -> archiveService.archive(admin.getId(), null))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("Sopstveni nalog arhivirate na svom profilu");
        assertThatThrownBy(() -> archiveService.archive(pending.getId(), null))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("Odbijte registraciju");
    }

    // ── Same role, own profile ───────────────────────────────────────────────

    @Test
    @DisplayName("a colleague of the SAME role may archive, restore and delete; of another role may not")
    void sameRoleOnly() {
        User supervisor = newUser("sup-a", "supervisor");
        User colleague = newUser("sup-b", "supervisor");
        User fresh = newUser("sup-c", "supervisor");
        User commercial = newUser("com", "commercial");
        entityManager.flush();
        entityManager.clear();

        signedInAs(supervisor);
        archiveService.archive(colleague.getId(), null);
        archiveService.restore(colleague.getId());
        assertThat(deletionService.preview(fresh.getId()).deletable()).isTrue();
        deletionService.delete(fresh.getId());

        assertThatThrownBy(() -> archiveService.archive(commercial.getId(), null))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> deletionService.preview(commercial.getId()))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> deletionService.delete(commercial.getId()))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> archiveService.restore(commercial.getId()))
                .isInstanceOf(AccessDeniedException.class);
        entityManager.flush();
        assertThat(userRepository.findById(fresh.getId())).isEmpty();
        assertThat(userRepository.findById(commercial.getId()).orElseThrow().getAccountStatus())
                .isEqualTo(UserAccountStatus.ACTIVE);
    }

    @Test
    @DisplayName("archiving oneself is signed with the password and says so in the e-mail")
    void archiveSelf() {
        User me = newUser("self", "commercial");
        sql("UPDATE users SET password_hash = '" + passwordEncoder.encode("tajna-123") + "' WHERE id = :id",
                me.getId());
        entityManager.flush();
        entityManager.clear();

        signedInAs(me);
        assertThatThrownBy(() -> archiveService.archiveSelf("pogresna"))
                .isInstanceOf(WrongPasswordException.class);
        archiveService.archiveSelf("tajna-123");
        entityManager.flush();
        entityManager.clear();

        assertThat(userRepository.findById(me.getId()).orElseThrow().getAccountStatus())
                .isEqualTo(UserAccountStatus.ARCHIVED);
        assertThat(count("""
                SELECT count(*) FROM outbox_events
                WHERE event_type = 'USER_ACCOUNT_ARCHIVED' AND aggregate_id = :id
                  AND payload ->> 'self' = 'true'""", me.getId())).isEqualTo(1);
    }

    @Test
    @DisplayName("the last active administrator cannot archive themselves")
    void lastAdminStays() {
        User me = newUser("last-admin");
        sql("""
                UPDATE users SET account_status = 'SUSPENDED'
                WHERE id <> :id AND account_status = 'ACTIVE'
                  AND role_id = (SELECT id FROM roles WHERE lower(role_name) = 'admin')""", me.getId());
        sql("UPDATE users SET password_hash = '" + passwordEncoder.encode("tajna-123") + "' WHERE id = :id",
                me.getId());
        entityManager.flush();
        entityManager.clear();

        signedInAs(me);
        assertThatThrownBy(() -> archiveService.archiveSelf("tajna-123"))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("jedini aktivan administratorski nalog");
    }

    // ── Helpers ──────────────────────────────────────────────────────────────

    private User newUser(String prefix) {
        return newUser(prefix, "admin");
    }

    private User newUser(String prefix, String roleName) {
        int n = COUNTER.incrementAndGet();
        Role role = roleRepository.findByRoleNameIgnoreCase(roleName).orElseThrow();
        return userRepository.saveAndFlush(User.builder()
                .username("it-" + prefix + "-" + n + "-" + System.nanoTime())
                .passwordHash("x")
                .firstName("Test")
                .lastName(prefix + n)
                .emailAddress("it-" + prefix + n + "-" + System.nanoTime() + "@example.rs")
                .role(role)
                .accountStatus(UserAccountStatus.ACTIVE)
                .active(true)
                .build());
    }

    private void signedInAs(User user) {
        User managed = userRepository.findById(user.getId()).orElseThrow();
        CustomUserDetails details = new CustomUserDetails(managed);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(details, null, details.getAuthorities()));
    }

    private void sql(String sql, Long id) {
        var query = entityManager.createNativeQuery(sql);
        if (sql.contains(":id")) {
            query.setParameter("id", id);
        }
        if (sql.trim().toUpperCase().startsWith("SELECT")) {
            query.getResultList();
        } else {
            query.executeUpdate();
        }
    }

    private Long scalar(String sql, Long id) {
        var query = entityManager.createNativeQuery(sql);
        if (sql.contains(":id")) {
            query.setParameter("id", id);
        }
        return ((Number) query.getSingleResult()).longValue();
    }

    private long count(String sql, Long id) {
        return scalar(sql, id);
    }
}
