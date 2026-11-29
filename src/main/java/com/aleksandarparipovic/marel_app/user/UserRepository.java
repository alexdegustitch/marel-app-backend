package com.aleksandarparipovic.marel_app.user;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.List;
import java.util.Optional;

public interface UserRepository extends JpaRepository<User, Long>, JpaSpecificationExecutor<User> {

    @EntityGraph(attributePaths = "role")
    Optional<User> findByUsername(String username);

    /**
     * The lookup sign-in uses.
     *
     * <p>Case-INSENSITIVE, because that is what the database already guarantees: the unique
     * index is on {@code lower(username)}, so "Admin" and "admin" can never be two people.
     * An exact-match lookup therefore refused a sign-in the schema had already promised was
     * unambiguous.
     */
    Optional<User> findByUsernameIgnoreCase(String username);

    boolean existsByUsername(String username);

    boolean existsByEmailAddress(String emailAddress);

    @EntityGraph(attributePaths = "role")
    Optional<User> findByEmailAddressIgnoreCase(String emailAddress);

    /**
     * The profile joined to a Google account, by Google's stable {@code sub}.
     *
     * <p>The FIRST thing the Google callback asks, before any address is
     * compared: this is the only identifier Google documents as stable, so it is
     * the one answer that survives somebody renaming their Gmail. At most one row
     * by uq_users_google_subject.
     */
    @EntityGraph(attributePaths = "role")
    Optional<User> findByGoogleSubject(String googleSubject);

    /**
     * The profile joined to a Google ADDRESS.
     *
     * <p>Asked only when the subject matched nothing, which happens for a link
     * made before the subject was recorded. Case-insensitive, like every other
     * address lookup here, and unambiguous by uq_users_google_email_ci.
     */
    @EntityGraph(attributePaths = "role")
    Optional<User> findByGoogleEmailIgnoreCase(String googleEmail);

    /**
     * The account belonging to one worker, if any.
     *
     * <p>Returns at most one because the database says so — uq_users_employee_id
     * is a unique index, not a convention. Used to refuse a second account for
     * the same worker with a sentence rather than a constraint violation.
     */
    Optional<User> findByEmployee_Id(Long employeeId);

    Page<User> findByUsernameContainingIgnoreCase(String username, Pageable pageable);

    /** How many accounts the directory lists at all — its tiles' "Svi". */
    long countByActiveTrue();

    /**
     * Just the ids of the active accounts, for the presence check.
     *
     * <p>Presence is answered by the session table for a LIST of candidates
     * (see {@code UserSessionService#onlineUserIds}), so the directory's
     * "who is here right now" needs the candidate ids and nothing else —
     * loading whole User rows to read one column would drag the role join
     * and every name along for no reader.
     */
    @org.springframework.data.jpa.repository.Query("select u.id from User u where u.active = true")
    List<Long> findActiveIds();

    /**
     * Active accounts per role, in one round trip.
     *
     * <p>Each row is {@code [roleName (String), count (Long)]}. A role nobody
     * active holds returns no row at all, which the stats DTO documents.
     */
    @org.springframework.data.jpa.repository.Query("""
            select r.roleName, count(u) from User u
            join u.role r
            where u.active = true
            group by r.roleName
            """)
    List<Object[]> countActiveByRole();

    Page<User> findByRole_RoleNameIgnoreCase(String roleName, Pageable pageable);

    Page<User> findByActive(Boolean active, Pageable pageable);

    List<User> findByActiveTrueAndArchivedAtIsNullOrderByFullNameAsc();

    List<User> findByActiveTrueAndArchivedAtIsNullAndRole_RoleNameIgnoreCaseOrderByFullNameAsc(String roleName);


    /**
     * Users who currently hold one of the given roles and can actually receive
     * notifications. Used to resolve notification recipients from a permission
     * rather than from a hard-coded role name at the call site.
     */
    @org.springframework.data.jpa.repository.Query("""
            select u from User u
            join fetch u.role r
            where lower(r.roleName) in :roleNames
              and u.accountStatus = com.aleksandarparipovic.marel_app.user.UserAccountStatus.ACTIVE
              and u.archivedAt is null
            """)
    java.util.List<User> findActiveByRoleNames(
            @org.springframework.data.repository.query.Param("roleNames") java.util.List<String> roleNames);

    /**
     * Every user who can actually receive a notification, whatever their role —
     * the same liveness conditions as {@link #findActiveByRoleNames}. For the
     * one event that is addressed to everybody: a colleague's birthday.
     */
    @org.springframework.data.jpa.repository.Query("""
            select u from User u
            where u.accountStatus = com.aleksandarparipovic.marel_app.user.UserAccountStatus.ACTIVE
              and u.archivedAt is null
            """)
    java.util.List<User> findAllNotifiable();

    /**
     * App users whose name, display name or username contains {@code q}, for the
     * global command-palette search. Case-insensitive, live accounts only; the
     * caller caps the page.
     */
    @org.springframework.data.jpa.repository.Query("""
            select u.id as id,
                   u.fullName as fullName,
                   u.displayName as displayName,
                   u.username as username,
                   r.roleName as roleName
            from User u
            left join u.role r
            where u.archivedAt is null
              and (lower(u.fullName) like lower(concat('%', :q, '%'))
                or lower(coalesce(u.displayName, '')) like lower(concat('%', :q, '%'))
                or lower(u.username) like lower(concat('%', :q, '%'))
                or lower(coalesce(u.emailAddress, '')) like lower(concat('%', :q, '%')))
            order by u.fullName asc, u.id asc
            """)
    List<com.aleksandarparipovic.marel_app.search.dto.UserSearchRow> searchTop(
            @org.springframework.data.repository.query.Param("q") String q, Pageable pageable);
}
