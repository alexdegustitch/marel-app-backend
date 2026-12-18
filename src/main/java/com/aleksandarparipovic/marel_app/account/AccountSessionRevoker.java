package com.aleksandarparipovic.marel_app.account;

import com.aleksandarparipovic.marel_app.auth.refresh.RefreshTokenRepository;
import com.aleksandarparipovic.marel_app.user.User;
import com.aleksandarparipovic.marel_app.user.UserRepository;
import com.aleksandarparipovic.marel_app.user_session.UserSession;
import com.aleksandarparipovic.marel_app.user_session.UserSessionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * Ends every session but the one asking.
 *
 * <p>Used after a sign-in credential changes. If the change was made by somebody
 * who should not have been able to, the sessions they were using are the ones
 * that stop working; and if it WAS the owner, a device they signed in on months
 * ago and forgot about is no longer holding a session against the old address.
 *
 * <p>Both halves are revoked, and they are different things: the {@code user_sessions}
 * row is what the "where am I signed in" screen reads, and the refresh-token
 * family is what actually mints new access tokens. Revoking only the session row
 * would leave a login that keeps refreshing itself and simply stops appearing in
 * the list.
 *
 * <p>Access tokens already issued are NOT revoked — they are self-contained and
 * short-lived by design. The window is the access token's remaining lifetime,
 * after which the refresh is refused and the session is over.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AccountSessionRevoker {

    private final UserSessionRepository sessionRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final UserRepository userRepository;

    /**
     * @param keepSessionId the family id of the session doing this, which stays.
     *                      Null keeps nothing — the caller could not identify
     *                      itself, and ending one session too many is the safe
     *                      direction to be wrong in.
     */
    @Transactional
    public void endOtherSessions(Long userId, String keepSessionId, String reason) {
        OffsetDateTime now = OffsetDateTime.now();
        List<UserSession> live = sessionRepository.findLiveByUserId(userId);
        // The owner whose credential changed is who ended these logins —
        // chk_user_sessions_revocation insists revoked_at and revoked_by
        // travel together, and a bare revoked_at was refused by the database.
        User owner = userRepository.getReferenceById(userId);

        int ended = 0;
        for (UserSession session : live) {
            if (keepSessionId != null && keepSessionId.equals(session.getFamilyId())) {
                continue;
            }

            session.setRevokedAt(now);
            session.setRevokedBy(owner);
            refreshTokenRepository.revokeAllByFamilyId(session.getFamilyId(), now, reason);
            ended++;
        }

        if (ended > 0) {
            log.info("Ended {} other session(s) for user {} after {}", ended, userId, reason);
        }
    }

    /**
     * Ends EVERY session of an account, on somebody else's decision — an
     * administrator archiving it. The administrator is recorded as the one who
     * ended them, because they did.
     *
     * <p>The access token a signed-in device still holds stops working at once
     * as well: {@code JwtAuthenticationFilter} refuses any account that is no
     * longer ACTIVE, so this only has to make sure no new token can be minted.
     */
    @Transactional
    public void endAllSessions(Long userId, Long revokedById, String reason) {
        OffsetDateTime now = OffsetDateTime.now();
        User revokedBy = userRepository.getReferenceById(revokedById);

        List<UserSession> live = sessionRepository.findLiveByUserId(userId);
        // All rows first, tokens second: the token revocation flushes and then
        // CLEARS the persistence context, so a session marked after the first
        // revocation would be detached and its change silently lost.
        for (UserSession session : live) {
            session.setRevokedAt(now);
            session.setRevokedBy(revokedBy);
        }
        for (UserSession session : live) {
            refreshTokenRepository.revokeAllByFamilyId(session.getFamilyId(), now, reason);
        }

        if (!live.isEmpty()) {
            log.info("Ended all {} session(s) of user {} after {}", live.size(), userId, reason);
        }
    }
}
