package com.aleksandarparipovic.marel_app.user.activity;

import com.aleksandarparipovic.marel_app.auth.CurrentUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Set;

/**
 * "Ko je šta uradio" — one person's activity, read from {@code audit_logs}.
 *
 * <p><b>Who sees what</b> (the owner's rule, 2026-12-13): the Direktor
 * ({@code admin}) and the Administrator ({@code supervisor}) see everything
 * anyone did; everybody else sees, in a colleague's feed, only what concerns
 * orders and requests — creating and editing orders, their notes and status, and
 * the razrada / vreme izrade requests. Never kartoni, workers, catalogue,
 * payroll or settings. A person always sees their own trail in full.
 */
@Service
@RequiredArgsConstructor
public class UserActivityService {

    static final int DEFAULT_SIZE = 30;
    static final int MAX_SIZE = 100;
    private static final Set<String> SEE_EVERYTHING = Set.of("ROLE_admin", "ROLE_supervisor");

    private final UserActivityRepository repository;
    private final NamedParameterJdbcTemplate jdbc;
    private final CurrentUserService currentUserService;

    @Transactional(readOnly = true)
    public ActivityPageDto activity(long userId, String before, Integer size) {
        int limit = size == null ? DEFAULT_SIZE : Math.max(1, Math.min(MAX_SIZE, size));
        OffsetDateTime cursor = parseCursor(before);
        Set<String> onlyTables = seesEverything(userId) ? null : ActivityCatalog.openTables();

        List<OffsetDateTime> times = repository.saveTimes(userId, cursor, onlyTables, limit + 1);
        boolean more = times.size() > limit;
        List<OffsetDateTime> page = more ? times.subList(0, limit) : times;

        List<ActivityRow> rows = repository.rowsAt(userId, page, onlyTables);
        List<ActivityEventDto> events = new ActivityTranslator(new JdbcActivityLookups(jdbc)).translate(rows);

        String next = more ? page.get(page.size() - 1).toInstant().toString() : null;
        return new ActivityPageDto(events, next);
    }

    private boolean seesEverything(long userId) {
        Long me = currentUserService.getCurrentUserId();
        if (me != null && me == userId) return true;
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null) return false;
        return auth.getAuthorities().stream().map(GrantedAuthority::getAuthority).anyMatch(SEE_EVERYTHING::contains);
    }

    private static OffsetDateTime parseCursor(String before) {
        if (before == null || before.isBlank()) return null;
        try {
            return OffsetDateTime.parse(before.trim());
        } catch (DateTimeParseException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Neispravna oznaka za učitavanje još aktivnosti.");
        }
    }
}
