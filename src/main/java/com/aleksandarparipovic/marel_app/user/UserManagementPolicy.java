package com.aleksandarparipovic.marel_app.user;

import com.aleksandarparipovic.marel_app.auth.CurrentUserService;
import com.aleksandarparipovic.marel_app.common.ConflictException;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

import java.util.Objects;

/**
 * Who may archive, restore or delete whose account (owner, 2026-12-18).
 *
 * <p>The administrator may act on any account; everybody else on the accounts
 * of THEIR OWN role — a supervisor on supervisors, commercial on commercial.
 * Nobody acts on their own account here: archiving oneself is a separate,
 * password-signed action on one's own profile ({@code POST /api/me/archive}),
 * and deleting oneself is not offered at all.
 *
 * <p>A relation between two accounts, not a capability, which is why it is not
 * in {@code RolePermissions}: no role "holds" it, every role has it over itself.
 */
@Component
@RequiredArgsConstructor
public class UserManagementPolicy {

    static final String ADMIN_ROLE = "admin";

    private final UserRepository userRepository;
    private final CurrentUserService currentUserService;

    /** The signed-in account. */
    public User actor() {
        Long actorId = currentUserService.getCurrentUserId();
        if (actorId == null) {
            throw new AccessDeniedException("Niste prijavljeni.");
        }
        return userRepository.findById(actorId)
                .orElseThrow(() -> new AccessDeniedException("Niste prijavljeni."));
    }

    /**
     * The target account, once it is established the caller may act on it.
     *
     * @param ownAccountMessage what to say when the target is the caller
     */
    public User requireMayManage(Long targetId, String ownAccountMessage) {
        User actor = actor();
        User target = userRepository.findById(targetId)
                .orElseThrow(() -> new EntityNotFoundException("Korisnik ne postoji: " + targetId));

        if (Objects.equals(actor.getId(), target.getId())) {
            throw new ConflictException(ownAccountMessage);
        }
        if (!mayManage(actor, target)) {
            throw new AccessDeniedException(
                    "Možete arhivirati, vratiti ili obrisati samo naloge svoje uloge.");
        }
        return target;
    }

    /** Admin over anyone; anyone else over another account of the same role. */
    public static boolean mayManage(User actor, User target) {
        if (actor.getRole() == null || target.getRole() == null) {
            return false;
        }
        String actorRole = actor.getRole().getRoleName();
        return ADMIN_ROLE.equalsIgnoreCase(actorRole)
                || actorRole.equalsIgnoreCase(target.getRole().getRoleName());
    }

    /**
     * Refuses to archive the last usable administrator: with nobody left in that
     * role, nobody could restore an account, approve a registration or edit roles.
     */
    public void requireNotLastAdmin(User target) {
        if (target.getRole() == null || !ADMIN_ROLE.equalsIgnoreCase(target.getRole().getRoleName())) {
            return;
        }
        long others = userRepository.findActiveByRoleNames(java.util.List.of(ADMIN_ROLE)).stream()
                .filter(u -> !Objects.equals(u.getId(), target.getId()))
                .count();
        if (others == 0) {
            throw new ConflictException(
                    "Ovo je jedini aktivan administratorski nalog. Pre arhiviranja neko drugi mora imati ulogu administratora.");
        }
    }
}
