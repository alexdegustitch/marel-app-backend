package com.aleksandarparipovic.marel_app.user;

import com.aleksandarparipovic.marel_app.account.PasswordPolicy;
import com.aleksandarparipovic.marel_app.account.UsernameRules;
import com.aleksandarparipovic.marel_app.auth.CurrentUserService;
import com.aleksandarparipovic.marel_app.common.ConflictException;
import com.aleksandarparipovic.marel_app.employee.Employee;
import com.aleksandarparipovic.marel_app.employee.repository.EmployeeRepository;
import com.aleksandarparipovic.marel_app.role.Role;
import com.aleksandarparipovic.marel_app.role.RoleRepository;
import com.aleksandarparipovic.marel_app.user.dto.UserDirectoryStatsDto;
import com.aleksandarparipovic.marel_app.user.dto.UserDto;
import com.aleksandarparipovic.marel_app.user_preferences.UserPreferences;
import com.aleksandarparipovic.marel_app.user_preferences.UserPreferencesRepository;
import com.aleksandarparipovic.marel_app.user_session.UserSessionService;
import com.aleksandarparipovic.marel_app.user.dto.UserOptionDto;
import com.aleksandarparipovic.marel_app.user.dto.UserUpdateRequest;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import com.fasterxml.jackson.databind.JsonNode;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class UserService {

    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final UserPreferencesRepository userPreferencesRepository;
    private final UserSessionService userSessionService;
    private final EmployeeRepository employeeRepository;
    private final PasswordEncoder passwordEncoder;
    private final CurrentUserService currentUserService;

    public UserDto getCurrentUser() {
        Authentication authentication =
                SecurityContextHolder.getContext().getAuthentication();

        assert authentication != null;
        String username = authentication.getName();

        User user = userRepository.findByUsername(username)
                .orElseThrow(() ->
                        new EntityNotFoundException("Korisnik nije pronađen: " + username + ".")
                );

        return UserMapper.toDto(user);
    }


    public UserDto getUserByUsername(String username) {
        User user = userRepository.findByUsername(username)
                .orElseThrow(() ->
                        new EntityNotFoundException("Korisnik nije pronađen: " + username + ".")
                );

        return UserMapper.toDto(user);
    }

    /**
     * One account by its numeric id, enriched the way the profile page shows it.
     *
     * <p>The directory enriches a whole page at once ({@link #enrichForDirectory});
     * a profile is one person, so the same two off-row facts — is this person here
     * right now, and the picture they chose — are looked up for the single id. Kept
     * here rather than reading the raw {@link UserMapper#toDto} so a colleague's
     * profile shows the same face and presence dot the directory just showed.
     */
    @Transactional(readOnly = true)
    public UserDto getUserById(Long id) {
        User user = userRepository.findById(id)
                .orElseThrow(() ->
                        new EntityNotFoundException("Korisnik nije pronađen: " + id)
                );

        UserDto dto = UserMapper.toDto(user);
        dto.setOnline(onlineIncludingSelf(List.of(user.getId())).contains(user.getId()));

        userPreferencesRepository.findById(user.getId()).ifPresent(preferences -> {
            JsonNode settings = preferences.getUiSettings();
            JsonNode avatar = settings == null ? null : settings.get("avatarKey");
            if (avatar != null && avatar.isTextual() && !avatar.asText().isBlank()) {
                dto.setAvatarKey(avatar.asText());
            }
            JsonNode photo = settings == null ? null : settings.get("avatarFileId");
            if (photo != null && photo.canConvertToLong()) {
                dto.setAvatarFileId(photo.asLong());
            }
        });

        return dto;
    }

    public UserDto create(String username, String password, String email, String firstName, String lastName, String mobilePhone, String roleName) {

        if (!UsernameRules.isValid(username)) {
            throw new IllegalArgumentException(UsernameRules.requirement());
        }

        if (userRepository.existsByUsername(username)) {
            throw new IllegalArgumentException("Korisničko ime je već zauzeto.");
        }

        if (userRepository.existsByEmailAddress(email)) {
            throw new IllegalArgumentException("Ova e-adresa se već koristi.");
        }

        // An account an administrator creates gets the same password rules as one
        // somebody registers for themselves. The person who ends up living with
        // this password is not the one typing it.
        List<String> passwordProblems = PasswordPolicy.violations(password, username, email);
        if (!passwordProblems.isEmpty()) {
            throw new IllegalArgumentException(String.join(" ", passwordProblems));
        }

        Role role = roleRepository.findByRoleNameIgnoreCase(roleName)
                .orElseThrow(() -> new IllegalArgumentException("Uloga nije pronađena."));

        User user = User.builder()
                .username(username)
                .passwordHash(passwordEncoder.encode(password))
                .emailAddress(email)
                .firstName(firstName)
                .lastName(lastName)
                .mobilePhone(mobilePhone)
                .role(role)
                .accountStatus(UserAccountStatus.ACTIVE)
                .active(true)
                .build();

        User saved = userRepository.save(user);
        return UserMapper.toDto(saved);
    }

    public Page<UserDto> getUsers(
            int page,
            int size,
            String username,
            String search,
            String role,
            Long employeeId,
            Boolean active,
            Boolean archived,
            Boolean online,
            Sort.Direction direction,
            String sortBy
    ) {
        Pageable pageable = PageRequest.of(page, size, Sort.by(direction, sortBy));

        Specification<User> spec = Specification.allOf();

        /*
         * "Na vezi" is not a column — it is a live heartbeat in the session
         * table. Resolved FIRST, into a plain id list, so the ordinary paged
         * query keeps doing everything else (search, role, sort) on top of it.
         * Nobody online is a normal morning, not an error: it answers with an
         * empty page rather than an IN () the database would refuse.
         */
        if (Boolean.TRUE.equals(online)) {
            Set<Long> onlineIds = onlineIncludingSelf(userRepository.findActiveIds());
            if (onlineIds.isEmpty()) {
                return Page.empty(pageable);
            }
            spec = spec.and(UserSpecifications.idIn(onlineIds));
        }

        if (username != null && !username.isBlank()) {
            spec = spec.and(UserSpecifications.usernameContains(username));
        }

        if (search != null && !search.isBlank()) {
            spec = spec.and(UserSpecifications.matches(search));
        }

        if (role != null && !role.isBlank()) {
            spec = spec.and(UserSpecifications.hasRole(role));
        }

        if (employeeId != null) {
            spec = spec.and(UserSpecifications.hasEmployee(employeeId));
        }

        if (active != null) {
            spec = spec.and(UserSpecifications.isActive(active));
        }

        /*
         * Soft delete sets ONLY archived_at (the account may still read
         * active=true), so "archived" is its own axis: without this filter an
         * archived account stays listed among the live ones.
         */
        if (archived != null) {
            spec = spec.and(UserSpecifications.isArchived(archived));
        }

        Page<UserDto> found = userRepository.findAll(spec, pageable).map(UserMapper::toDto);
        return enrichForDirectory(found);
    }

    /**
     * The two things the directory shows that are not on the user row: the
     * picture they chose, and whether they are here right now.
     *
     * <p>Both are looked up ONCE for the whole page. Asking per row is how a
     * twenty-five-row list becomes fifty queries, and presence in particular has
     * a batch query written for exactly this.
     *
     * <p>Only the paged directory calls this. Every other response that carries a
     * UserDto leaves both null, because nothing else displays them and reading
     * somebody's preferences to throw the answer away is work for nobody.
     */
    private Page<UserDto> enrichForDirectory(Page<UserDto> page) {
        List<Long> ids = page.getContent().stream().map(UserDto::getId).toList();
        if (ids.isEmpty()) {
            return page;
        }

        Set<Long> online = onlineIncludingSelf(ids);

        Map<Long, String> avatars = new HashMap<>();
        Map<Long, Long> photos = new HashMap<>();
        for (UserPreferences preferences : userPreferencesRepository.findAllById(ids)) {
            JsonNode settings = preferences.getUiSettings();
            JsonNode avatar = settings == null ? null : settings.get("avatarKey");
            if (avatar != null && avatar.isTextual() && !avatar.asText().isBlank()) {
                avatars.put(preferences.getUserId(), avatar.asText());
            }
            JsonNode photo = settings == null ? null : settings.get("avatarFileId");
            if (photo != null && photo.canConvertToLong()) {
                photos.put(preferences.getUserId(), photo.asLong());
            }
        }

        return page.map(user -> {
            user.setAvatarKey(avatars.get(user.getId()));
            user.setAvatarFileId(photos.get(user.getId()));
            user.setOnline(online.contains(user.getId()));
            return user;
        });
    }

    /**
     * The numbers over the directory: how many accounts, how many here right
     * now, how they split by role. Each figure backs a filter tile, so they
     * count exactly what the filtered list would show — active accounts.
     */
    @Transactional(readOnly = true)
    public UserDirectoryStatsDto getDirectoryStats() {
        long total = userRepository.countByActiveTrue();
        long online = onlineIncludingSelf(userRepository.findActiveIds()).size();

        List<UserDirectoryStatsDto.RoleCount> roles = userRepository.countActiveByRole().stream()
                .map(row -> new UserDirectoryStatsDto.RoleCount((String) row[0], (Long) row[1]))
                .toList();

        return new UserDirectoryStatsDto(total, online, roles);
    }

    /**
     * The online set for a list of candidates, with the CALLER always in it.
     *
     * <p>Presence is a heartbeat, and the heartbeat pauses while the browser tab
     * is in the background — so somebody who looks away for two minutes and comes
     * back would, for one refresh, see themselves counted as absent and the
     * presence corner blink out. But the person asking "who is here" is here:
     * they just made this request. So the caller is folded into their own answer.
     *
     * <p>This is strictly per-request and never leaks: self is added only when
     * self is among the candidates being asked about, so it marks nobody online
     * in anybody else's view. A colleague genuinely away still reads as away.
     */
    private Set<Long> onlineIncludingSelf(List<Long> candidateIds) {
        Set<Long> online = new HashSet<>(userSessionService.onlineUserIds(candidateIds));
        Long selfId = currentUserService.getCurrentUserId();
        if (selfId != null && candidateIds.contains(selfId)) {
            online.add(selfId);
        }
        return online;
    }

    @Transactional(readOnly = true)
    public List<UserOptionDto> getActiveUserOptions(String userType) {
        List<User> users;

        if (userType == null || userType.isBlank()) {
            users = userRepository.findByActiveTrueAndArchivedAtIsNullOrderByFullNameAsc();
        } else {
            users = userRepository.findByActiveTrueAndArchivedAtIsNullAndRole_RoleNameIgnoreCaseOrderByFullNameAsc(userType);
        }

        return users
                .stream()
                .map(user -> new UserOptionDto(user.getId(), user.getUsername(), user.getFullName()))
                .toList();
    }

    @Transactional
    public UserDto update(Long id, UserUpdateRequest request) {

        User user = userRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Korisnik nije pronađen."));

        /*
         * A username is chosen once, at registration, and never again — not by its
         * owner and not by an administrator. It is what somebody signs in with and
         * what the audit trail says did a thing, and those rows carry no second
         * identifier to fall back on when it moves.
         *
         * Refused out loud rather than ignored: an administrator who types a new
         * username and watches nothing happen will try again.
         */
        if (request.getUsername() != null) {
            throw new IllegalArgumentException(
                    "Korisničko ime se ne može promeniti nakon kreiranja naloga.");
        }

        if (request.getEmailAddress() != null) {
            user.setEmailAddress(request.getEmailAddress());
        }

        if (request.getFirstName() != null && !request.getFirstName().isBlank()) {
            user.setFirstName(request.getFirstName());
        }

        if (request.getLastName() != null && !request.getLastName().isBlank()) {
            user.setLastName(request.getLastName());
        }

        if (request.getMobilePhone() != null) {
            user.setMobilePhone(request.getMobilePhone());
        }

        if (request.getDisplayName() != null) {
            String displayName = request.getDisplayName().trim();
            user.setDisplayName(displayName.isEmpty() ? null : displayName);
        }

        if (request.getActive() != null) {
            user.setActive(request.getActive());
        }

        if (request.getPassword() != null && !request.getPassword().isBlank()) {
            // The SAME rules a person gets when changing their own. A reset that
            // could set "1234" would make the policy advisory, and the account it
            // weakens is somebody else's.
            List<String> problems = PasswordPolicy.violations(
                    request.getPassword(), user.getUsername(), user.getEmailAddress());
            if (!problems.isEmpty()) {
                throw new IllegalArgumentException(String.join(" ", problems));
            }
            user.setPasswordHash(passwordEncoder.encode(request.getPassword()));
        }

        if (request.getRoleName() != null) {
            Role role = roleRepository.findByRoleNameIgnoreCase(request.getRoleName())
                    .orElseThrow(() -> new IllegalArgumentException("Uloga nije pronađena."));

            user.setRole(role);
        }

        applyEmployeeLink(user, request);

        // Flushed so the DB-generated full_name is re-read before mapping —
        // otherwise a rename answers with the new parts and the old full name.
        return UserMapper.toDto(userRepository.saveAndFlush(user));
    }


    @Transactional
    public void softDelete(Long id) {

        User user = userRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Korisnik nije pronađen."));

        user.setArchivedAt(OffsetDateTime.now());

        userRepository.save(user);
    }

    @Transactional
    public void restore(Long id) {
        User user = userRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Korisnik nije pronađen."));

        user.setArchivedAt(null);
    }



    /**
     * Say which worker an account belongs to.
     *
     * <p>Its own operation, not a field on {@link #update}, because a different
     * set of people may do it: supervisors know who on the floor is who, and are
     * meant to be able to answer this without also being able to set roles and
     * passwords. Two entry points, one rule — {@link #applyEmployeeLink} is what
     * both go through.
     */
    @Transactional
    public UserDto linkEmployee(Long userId, Long employeeId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new EntityNotFoundException("Korisnik nije pronađen: " + userId));

        UserUpdateRequest request = new UserUpdateRequest();
        request.setEmployeeId(employeeId);
        applyEmployeeLink(user, request);

        return UserMapper.toDto(userRepository.save(user));
    }

    /**
     * Cut the link. The account stays; it simply stops being a worker's.
     * The password was already confirmed at the controller.
     */
    @Transactional
    public UserDto unlinkEmployee(Long userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new EntityNotFoundException("Korisnik nije pronađen: " + userId));

        user.setEmployee(null);

        return UserMapper.toDto(userRepository.save(user));
    }

    /**
     * Say which worker this account is, or that it is none.
     *
     * <p>Kept apart from {@link #update} because it is the only field there that
     * can be wrong in a way that matters: getting a name or a phone number wrong
     * is a typo somebody corrects, while getting this wrong shows one person
     * another person's payslip. So it is checked rather than assigned.
     *
     * <p>Three refusals, all of them answered with a sentence instead of a
     * constraint violation the caller cannot read:
     * <ul>
     *   <li>both fields at once — null already means "leave it", so a request
     *       that says set-it AND clear-it has no single intention to carry out;
     *   <li>a worker who does not exist;
     *   <li>a worker who already has a different account. The database enforces
     *       this too (uq_users_employee_id); this is so the person doing it is
     *       told whose account is in the way;
     *   <li>an account that already belongs to a DIFFERENT worker. Moving it
     *       would silently cut the old link, and cutting a link is signed with a
     *       password (owner, 2026-12-14) — so the old one is let go of first,
     *       on purpose, and only then is the account free.
     * </ul>
     *
     * <p>Unlinking is not done here at all: it goes through
     * {@link #unlinkEmployee}, behind the route that asks for the password.
     * The general account PATCH refuses it rather than becoming the way around.
     */
    private void applyEmployeeLink(User user, UserUpdateRequest request) {
        boolean unlink = Boolean.TRUE.equals(request.getUnlinkEmployee());

        if (unlink && request.getEmployeeId() != null) {
            throw new IllegalArgumentException(
                    "Ne mogu istovremeno da povežem nalog sa radnikom i da raskinem vezu.");
        }

        if (unlink) {
            throw new IllegalArgumentException(
                    "Veza sa radnikom se raskida na stranici radnika, uz potvrdu lozinkom.");
        }

        if (request.getEmployeeId() == null) {
            return;
        }

        Employee employee = employeeRepository.findById(request.getEmployeeId())
                .orElseThrow(() -> new EntityNotFoundException(
                        "Radnik nije pronađen: " + request.getEmployeeId()));

        userRepository.findByEmployee_Id(employee.getId())
                .filter(existing -> !existing.getId().equals(user.getId()))
                .ifPresent(existing -> {
                    throw new ConflictException("Radnik " + employee.getFullName()
                            + " je već povezan sa nalogom „" + existing.getUsername()
                            + "”. Prvo raskinite tu vezu.");
                });

        Employee current = user.getEmployee();
        if (current != null && !current.getId().equals(employee.getId())) {
            throw new ConflictException("Nalog „" + user.getUsername()
                    + "” je već povezan sa radnikom " + current.getFullName()
                    + ". Prvo raskinite tu vezu.");
        }

        user.setEmployee(employee);
    }
}
