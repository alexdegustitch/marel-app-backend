package com.aleksandarparipovic.marel_app;

import com.aleksandarparipovic.marel_app.role.Role;
import com.aleksandarparipovic.marel_app.role.RoleRepository;
import com.aleksandarparipovic.marel_app.support.AbstractIntegrationTest;
import com.aleksandarparipovic.marel_app.user.User;
import com.aleksandarparipovic.marel_app.user.UserAccountStatus;
import com.aleksandarparipovic.marel_app.user.UserRepository;
import com.aleksandarparipovic.marel_app.user_preferences.UserPreferencesService;
import com.aleksandarparipovic.marel_app.user_preferences.dto.UserPreferencesUpdateRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * How a user left each page is remembered for that user alone, and one page's memory
 * never costs another's. NOT {@code @Transactional}: every call commits, as real ones do.
 */
class UserPageViewsIT extends AbstractIntegrationTest {

    private static final String WORKERS = "analytics.employees";
    private static final String DAYS = "analytics.days";

    @Autowired private UserPreferencesService service;
    @Autowired private UserRepository userRepository;
    @Autowired private RoleRepository roleRepository;

    @Test
    @DisplayName("a page is remembered for its own user, beside the other pages")
    void rememberedPerUserAndPage() {
        Long one = newUser();
        Long other = newUser();

        service.updatePageView(one, WORKERS, Map.of("chart", false));
        service.updatePageView(one, DAYS, Map.of("chart", false, "rows", 20));

        assertThat(views(one)).isEqualTo(Map.of(
                WORKERS, Map.of("chart", false),
                DAYS, Map.of("chart", false, "rows", 20)));
        assertThat(views(other)).isNull();
    }

    @Test
    @DisplayName("null forgets one setting, and a page with none left is gone")
    void nullForgets() {
        Long user = newUser();
        service.updatePageView(user, DAYS, Map.of("chart", false, "rows", 20));

        service.updatePageView(user, DAYS, forget("chart"));
        assertThat(views(user)).isEqualTo(Map.of(DAYS, Map.of("rows", 20)));

        service.updatePageView(user, DAYS, forget("rows"));
        assertThat(views(user)).isNull();
    }

    @Test
    @DisplayName("saving the avatar from a client with old page views leaves the stored ones, and the other way round")
    void wholeWriteKeepsPageViews() {
        Long user = newUser();
        service.updatePageView(user, WORKERS, Map.of("chart", false));

        UserPreferencesUpdateRequest avatar = new UserPreferencesUpdateRequest();
        avatar.setUiSettings(Map.of("avatarKey", "av-02", "pageViews", Map.of(DAYS, Map.of("chart", false))));
        service.update(user, avatar);
        assertThat(views(user)).isEqualTo(Map.of(WORKERS, Map.of("chart", false)));

        service.updatePageView(user, WORKERS, forget("chart"));
        assertThat(service.get(user).uiSettings()).isEqualTo(Map.of("avatarKey", "av-02"));
    }

    @Test
    @DisplayName("two machines remembering different pages at once both land")
    void concurrentPagesBothLand() throws Exception {
        Long user = newUser();
        service.get(user);
        List<Throwable> failures = new CopyOnWriteArrayList<>();
        ExecutorService pool = Executors.newFixedThreadPool(4);
        IntStream.range(0, 24).forEach(i -> pool.submit(() -> {
            try {
                service.updatePageView(user, "page-" + i, Map.of("chart", false));
            } catch (Throwable t) {
                failures.add(t);
            }
        }));
        pool.shutdown();

        assertThat(pool.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
        assertThat(failures).isEmpty();
        assertThat((Map<?, ?>) views(user)).hasSize(24);
    }

    @Test
    @DisplayName("a malformed page name or an oversized memory is refused")
    void refusesNonsense() {
        Long user = newUser();
        assertThatThrownBy(() -> service.updatePageView(user, "Analytics Employees", Map.of("chart", false)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.updatePageView(user, "a".repeat(81), Map.of("chart", false)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.updatePageView(user, DAYS, Map.of("chart", "x".repeat(17_000))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(views(user)).isNull();
    }

    private Object views(Long userId) {
        return service.get(userId).uiSettings().get("pageViews");
    }

    private static Map<String, Object> forget(String name) {
        Map<String, Object> changes = new HashMap<>();
        changes.put(name, null);
        return changes;
    }

    private Long newUser() {
        Role role = roleRepository.findAll().stream().findFirst().orElseThrow();
        String name = "view-" + System.nanoTime();
        return userRepository.save(User.builder()
                .username(name)
                .passwordHash("x")
                .firstName("Test")
                .lastName("View")
                .emailAddress(name + "@example.rs")
                .role(role)
                .accountStatus(UserAccountStatus.ACTIVE)
                .active(true)
                .build()).getId();
    }
}
