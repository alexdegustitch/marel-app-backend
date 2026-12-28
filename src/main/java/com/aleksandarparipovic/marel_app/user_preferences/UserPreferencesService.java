package com.aleksandarparipovic.marel_app.user_preferences;

import com.aleksandarparipovic.marel_app.user.User;
import com.aleksandarparipovic.marel_app.user.UserRepository;
import com.aleksandarparipovic.marel_app.user_preferences.dto.UserPreferencesResponse;
import com.aleksandarparipovic.marel_app.user_preferences.dto.UserPreferencesUpdateRequest;
import com.aleksandarparipovic.marel_app.common.JsonPayloads;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;


/**
 * A user's global preferences.
 *
 * <p>Created lazily on first read rather than backfilled for every existing user
 * or wired into user creation — no row is a valid state meaning "all defaults".
 */
@Service
@RequiredArgsConstructor
public class UserPreferencesService {

    /** Mirrors chk_user_preferences_ui_settings; rejected here with a readable message. */
    private static final int MAX_UI_SETTINGS_BYTES = 16 * 1024;

    /**
     * Where the remembered look of each page lives inside ui_settings:
     * {@code {"pageViews": {"analytics.employees": {"chart": false}}}}.
     */
    static final String PAGE_VIEWS = "pageViews";

    /** Lowercase words joined by dots or dashes: "analytics.employees", "work-orders". */
    private static final Pattern PAGE_KEY = Pattern.compile("[a-z0-9]+(?:[.-][a-z0-9]+)*");
    private static final int MAX_PAGE_KEY_LENGTH = 80;

    private final UserPreferencesRepository preferencesRepository;
    private final UserRepository userRepository;

    @Transactional
    public UserPreferences getOrCreateForUser(Long userId) {
        return preferencesRepository.findById(userId)
                .orElseGet(() -> createForUser(userId));
    }

    /**
     * The same row, taken with a write lock, for the update path.
     *
     * <p>Two of a user's own preference writes firing close together (the theme
     * sync and, say, the sidebar toggle) used to race the {@code @Version}
     * column and fail the second request — a theme change that snapped back.
     * Locking the row here makes those overlapping writes queue instead of race,
     * so each reads the fresh version. A row that does not exist yet has nothing
     * to lock; it is created, and the ordinary version check guards the rare
     * first-write-ever collision.
     */
    private UserPreferences getOrCreateForUpdate(Long userId) {
        return preferencesRepository.findByIdForUpdate(userId)
                .orElseGet(() -> createForUser(userId));
    }

    private UserPreferences createForUser(Long userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new EntityNotFoundException(
                        "Korisnik nije pronađen: " + userId));
        return preferencesRepository.save(UserPreferences.builder()
                .user(user)
                .uiSettings(JsonPayloads.emptyObject())
                .build());
    }

    @Transactional
    public UserPreferencesResponse get(Long userId) {
        return toResponse(getOrCreateForUser(userId));
    }

    /**
     * Applies only known fields. Anything else in the request body is ignored
     * rather than persisted, so a client cannot invent preferences.
     */
    @Transactional
    public UserPreferencesResponse update(Long userId, UserPreferencesUpdateRequest request) {
        UserPreferences preferences = getOrCreateForUpdate(userId);

        if (request.getTheme() != null) {
            preferences.setTheme(request.getTheme());
        }
        if (request.getLanguage() != null) {
            preferences.setLanguage(request.getLanguage().trim());
        }
        if (request.getTimezone() != null) {
            preferences.setTimezone(request.getTimezone().trim());
        }
        if (request.getDateFormat() != null) {
            preferences.setDateFormat(request.getDateFormat().trim());
        }
        if (request.getTimeFormat() != null) {
            preferences.setTimeFormat(request.getTimeFormat().trim());
        }
        if (request.getNumberFormat() != null) {
            preferences.setNumberFormat(request.getNumberFormat().trim());
        }
        if (request.getUiDensity() != null) {
            preferences.setUiDensity(request.getUiDensity());
        }
        if (request.getRowsPerPage() != null) {
            preferences.setRowsPerPage(request.getRowsPerPage());
        }
        if (request.getSidebarCollapsed() != null) {
            preferences.setSidebarCollapsed(request.getSidebarCollapsed());
        }
        if (request.getEmailNotificationsEnabled() != null) {
            preferences.setEmailNotificationsEnabled(request.getEmailNotificationsEnabled());
        }
        if (request.getInAppNotificationsEnabled() != null) {
            preferences.setInAppNotificationsEnabled(request.getInAppNotificationsEnabled());
        }
        if (request.getUiSettings() != null) {
            preferences.setUiSettings(validateUiSettings(
                    withStoredPageViews(request.getUiSettings(), preferences.getUiSettings())));
        }

        return toResponse(preferences);
    }

    /**
     * Remembers how this user left one page: which parts are folded, and later
     * whatever else a page lets them set.
     *
     * <p>Merged here, under the row lock, rather than sent back whole by the client:
     * the same person may be signed in on two machines, and a page folded on one must
     * not undo what the other just remembered about a different page, nor put back an
     * old profile photo.
     *
     * <p>A {@code null} value forgets that setting, so the page returns to its default.
     * The names inside a page belong to the frontend; the backend only bounds them.
     */
    @Transactional
    public UserPreferencesResponse updatePageView(
            Long userId, String pageKey, Map<String, Object> changes) {
        if (pageKey == null || pageKey.length() > MAX_PAGE_KEY_LENGTH
                || !PAGE_KEY.matcher(pageKey).matches()) {
            throw new IllegalArgumentException("Neispravan naziv stranice: " + pageKey);
        }

        UserPreferences preferences = getOrCreateForUpdate(userId);
        Map<String, Object> settings = new LinkedHashMap<>(JsonPayloads.toMap(preferences.getUiSettings()));
        Map<String, Object> views = copyOfObject(settings.get(PAGE_VIEWS));
        Map<String, Object> page = copyOfObject(views.get(pageKey));

        changes.forEach((name, value) -> {
            if (value == null) {
                page.remove(name);
            } else {
                page.put(name, value);
            }
        });

        putOrRemove(views, pageKey, page);
        putOrRemove(settings, PAGE_VIEWS, views);
        preferences.setUiSettings(validateUiSettings(settings));
        return toResponse(preferences);
    }

    /**
     * A whole-object write of ui_settings (the avatar, the dashboard's window) carries
     * whatever page views its client last read, which may be hours old. The stored ones stand.
     */
    private static Map<String, Object> withStoredPageViews(Map<String, Object> incoming, JsonNode stored) {
        Map<String, Object> settings = new LinkedHashMap<>(incoming);
        putOrRemove(settings, PAGE_VIEWS, copyOfObject(JsonPayloads.toMap(stored).get(PAGE_VIEWS)));
        return settings;
    }

    private static Map<String, Object> copyOfObject(Object value) {
        Map<String, Object> copy = new LinkedHashMap<>();
        if (value instanceof Map<?, ?> map) {
            map.forEach((name, item) -> copy.put(String.valueOf(name), item));
        }
        return copy;
    }

    private static void putOrRemove(Map<String, Object> target, String name, Map<String, Object> value) {
        if (value.isEmpty()) {
            target.remove(name);
        } else {
            target.put(name, value);
        }
    }

    /**
     * Read by the notification fan-out. Defaults to enabled when no row exists yet,
     * so a user who has never opened settings still gets told about things.
     */
    @Transactional(readOnly = true)
    public boolean inAppNotificationsEnabled(Long userId) {
        return preferencesRepository.findById(userId)
                .map(UserPreferences::getInAppNotificationsEnabled)
                .orElse(true);
    }

    @Transactional(readOnly = true)
    public boolean emailNotificationsEnabled(Long userId) {
        return preferencesRepository.findById(userId)
                .map(UserPreferences::getEmailNotificationsEnabled)
                .orElse(true);
    }

    /**
     * ui_settings must be a JSON object of bounded size — never an array, scalar or
     * unbounded blob. Checked here so the caller gets a 400 with an explanation
     * rather than a raw constraint violation.
     */
    private static JsonNode validateUiSettings(Map<String, Object> uiSettings) {
        JsonNode node = JsonPayloads.toNode(uiSettings);
        if (!node.isObject()) {
            throw new IllegalArgumentException("ui_settings mora da bude JSON objekat.");
        }
        if (JsonPayloads.byteSize(node) > MAX_UI_SETTINGS_BYTES) {
            throw new IllegalArgumentException(
                    "ui_settings je prevelik (maksimum " + MAX_UI_SETTINGS_BYTES + " bajtova).");
        }
        return node;
    }

    private UserPreferencesResponse toResponse(UserPreferences p) {
        return new UserPreferencesResponse(
                p.getUserId(),
                p.getTheme(),
                p.getLanguage(),
                p.getTimezone(),
                p.getDateFormat(),
                p.getTimeFormat(),
                p.getNumberFormat(),
                p.getUiDensity(),
                p.getRowsPerPage(),
                p.getSidebarCollapsed(),
                p.getEmailNotificationsEnabled(),
                p.getInAppNotificationsEnabled(),
                JsonPayloads.toMap(p.getUiSettings())
        );
    }
}
