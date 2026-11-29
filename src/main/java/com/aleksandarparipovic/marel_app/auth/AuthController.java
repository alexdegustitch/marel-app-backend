package com.aleksandarparipovic.marel_app.auth;

import com.aleksandarparipovic.marel_app.auth.dto.GoogleCompleteRegistrationRequest;
import com.aleksandarparipovic.marel_app.auth.dto.GoogleExchangeRequest;
import com.aleksandarparipovic.marel_app.auth.dto.LoginRequest;
import com.aleksandarparipovic.marel_app.auth.dto.LoginResponse;
import com.aleksandarparipovic.marel_app.auth.dto.RefreshTokenRequest;
import com.aleksandarparipovic.marel_app.auth.dto.RegisterRequest;
import com.aleksandarparipovic.marel_app.auth.dto.RegisterResponse;
import com.aleksandarparipovic.marel_app.auth.google.GoogleHandoffCodeStore;
import com.aleksandarparipovic.marel_app.auth.google.GoogleLinkCodeStore;
import com.aleksandarparipovic.marel_app.auth.google.GoogleOAuthService;
import com.aleksandarparipovic.marel_app.auth.google.GooglePendingRegistrationStore;
import com.aleksandarparipovic.marel_app.auth.google.GoogleUserInfo;
import com.aleksandarparipovic.marel_app.auth.google.OAuthStateStore;
import com.aleksandarparipovic.marel_app.role.RoleService;
import com.aleksandarparipovic.marel_app.role.dto.RoleDto;
import com.aleksandarparipovic.marel_app.user.User;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.List;

@Slf4j
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;
    private final RoleService roleService;
    private final GoogleOAuthService googleOAuthService;
    private final OAuthStateStore oAuthStateStore;
    private final GoogleHandoffCodeStore googleHandoffCodeStore;
    private final GooglePendingRegistrationStore googlePendingRegistrationStore;
    private final GoogleLinkCodeStore googleLinkCodeStore;

    @Value("${app.deep-link.scheme:marel}")
    private String deepLinkScheme;

    @Value("${app.web-app-url:http://localhost:5123}")
    private String webAppUrl;

    @Value("${app.security.refresh-token.cookie-name:refresh_token}")
    private String refreshTokenCookieName;

    @Value("${app.security.refresh-token.cookie-secure:false}")
    private boolean refreshTokenCookieSecure;

    @Value("${app.security.refresh-token.cookie-same-site:Lax}")
    private String refreshTokenCookieSameSite;

    @Value("${app.security.refresh-token.ttl-seconds:2592000}")
    private long refreshTokenTtlSeconds;

    @PostMapping("/login")
    public ResponseEntity<LoginResponse> login(
            @RequestBody @Valid LoginRequest request,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse
    ) {
        LoginResponse response = authService.login(
                request.getUsername(),
                request.getPassword(),
                clientIp(httpRequest),
                userAgent(httpRequest)
        );
        // Absent = remembered: older clients sent no flag and always got a persistent cookie.
        boolean remember = request.getRememberMe() == null || request.getRememberMe();
        writeRefreshCookie(httpResponse, response.getRefreshToken(), remember);
        return ResponseEntity.ok(response);
    }

    @GetMapping("/registrable-roles")
    public ResponseEntity<List<RoleDto>> registrableRoles() {
        return ResponseEntity.ok(roleService.findRegistrable());
    }

    @PostMapping("/register")
    public ResponseEntity<RegisterResponse> register(@RequestBody @Valid RegisterRequest request) {
        return ResponseEntity.ok(authService.register(request));
    }

    private static final String CLIENT_DESKTOP = "desktop";
    private static final String CLIENT_WEB = "web";
    private static final String INTENT_LOGIN = "login";
    private static final String INTENT_REGISTER = "register";

    @GetMapping("/google/login")
    public ResponseEntity<?> googleLogin(
            @RequestParam(required = false, defaultValue = CLIENT_DESKTOP) String client,
            @RequestParam(required = false, defaultValue = INTENT_LOGIN) String intent
    ) {
        String clientType = CLIENT_WEB.equals(client) ? CLIENT_WEB : CLIENT_DESKTOP;

        if (!googleOAuthService.isConfigured()) {
            // A full-page navigation lands here, so throwing put the person on a
            // raw JSON error page outside the application with nothing to click.
            // An installation without Google credentials is a configuration state,
            // not a fault: say so back inside the app, the way the callback does.
            return respondWithResult(clientType, "error", "google_not_configured");
        }

        String intentType = INTENT_REGISTER.equals(intent) ? INTENT_REGISTER : INTENT_LOGIN;
        String state = oAuthStateStore.issue(clientType, intentType);
        URI redirectUri = googleOAuthService.buildAuthorizationUrl(state);

        return ResponseEntity.status(HttpStatus.FOUND)
                .location(redirectUri)
                .build();
    }

    @GetMapping("/google/callback")
    public ResponseEntity<?> googleCallback(
            @RequestParam(required = false) String code,
            @RequestParam(required = false) String state,
            @RequestParam(required = false) String error
    ) {
        OAuthStateStore.Entry entry = state == null ? null : oAuthStateStore.consumeIfValid(state).orElse(null);

        if (error != null || code == null || entry == null) {
            // Unknown client/intent (missing/expired state) — desktop landing page is the
            // safer default since a bare redirect to a plain web URL would silently strand
            // a desktop-app user with no way back into the app.
            String clientType = entry != null ? entry.clientType() : CLIENT_DESKTOP;
            return respondWithResult(clientType, "error", "google_failed");
        }

        try {
            GoogleUserInfo info = googleOAuthService.exchangeCodeForUserInfo(code);

            if (OAuthStateStore.INTENT_LINK.equals(entry.intent())) {
                return respondWithLinkResult(entry, info);
            }

            java.util.Optional<User> existing = authService.findGoogleUserForLogin(info);

            if (existing.isEmpty()) {
                if (!INTENT_REGISTER.equals(entry.intent())) {
                    // Login intent must never provision an account — a missing account is a
                    // distinct, explicit error, not a silent signup.
                    return respondWithResult(entry.clientType(), "error", "no_account");
                }
                // No local account yet: don't create one blind — the user still needs to pick
                // a role (and optionally enter a phone number), same as normal registration.
                String registerCode = googlePendingRegistrationStore.issue(
                        new GooglePendingRegistrationStore.GoogleProfile(
                                info.subject(), info.email(), info.givenName(), info.familyName())
                );
                return respondWithResult(entry.clientType(), "registerCode", registerCode);
            }

            User user = existing.get();
            if (!Boolean.TRUE.equals(user.getActive()) || user.getArchivedAt() != null) {
                return respondWithResult(entry.clientType(), "error", "pending_approval");
            }

            try {
                // A profile matched only by its account address gets the join
                // recorded now, so it is matched by subject from here on.
                authService.recordGoogleJoinOnSignIn(user.getId(), info);
            } catch (Exception joinEx) {
                // Never let the join cost the person their sign-in.
                log.warn("[AuthController] Could not record Google join for user {}", user.getId(), joinEx);
            }

            String handoffCode = googleHandoffCodeStore.issue(user.getId());
            return respondWithResult(entry.clientType(), "code", handoffCode);
        } catch (Exception ex) {
            log.error("[AuthController] Google OAuth callback failed", ex);
            return respondWithResult(entry.clientType(), "error", "google_failed");
        }
    }

    /**
     * The join half of the callback: Google has confirmed an identity for a
     * profile that asked from inside the application.
     *
     * <p>Nothing is WRITTEN here. The callback is an unauthenticated request
     * arriving from a browser redirect, so it only hands back a one-time code;
     * the application posts that code with its token and the join is applied
     * there, by the profile's own session. {@link GoogleLinkCodeStore} says why.
     *
     * <p>An address Google itself does not vouch for is refused: a join is
     * recorded by subject, so an unverified address would not weaken the match —
     * but it WOULD be shown back to its owner on the profile page as the account
     * they are joined to, and that statement has to be true.
     */
    private ResponseEntity<?> respondWithLinkResult(OAuthStateStore.Entry entry, GoogleUserInfo info) {
        if (entry.userId() == null) {
            // A link state is only ever issued with a profile on it; without one
            // there is nothing this round-trip could be about.
            log.warn("[AuthController] Google link callback carried no user id");
            return respondWithResult(entry.clientType(), "error", "google_failed");
        }

        if (!info.emailVerified()) {
            return respondWithResult(entry.clientType(), "error", "google_email_unverified");
        }

        String linkCode = googleLinkCodeStore.issue(new GoogleLinkCodeStore.PendingLink(
                entry.userId(), info.subject(), info.email()));

        return respondWithResult(entry.clientType(), "linkCode", linkCode);
    }

    private ResponseEntity<?> respondWithResult(String clientType, String paramName, String paramValue) {
        String encodedValue = java.net.URLEncoder.encode(paramValue, java.nio.charset.StandardCharsets.UTF_8);

        if (CLIENT_WEB.equals(clientType)) {
            // Plain browser: a normal same-origin HTTP redirect back into the web app works
            // natively — no custom scheme involved.
            // HashRouter: query params must live after the "#" or react-router never sees them.
            URI target = URI.create(webAppUrl + "/#/auth/google-callback?" + paramName + "=" + encodedValue);
            return ResponseEntity.status(HttpStatus.FOUND).location(target).build();
        }
        // Desktop app: browsers do not reliably follow a bare HTTP 302 to a custom URL scheme
        // (the tab just hangs with no error) — a small landing page that redirects via
        // window.location.href, with a manual fallback link, is the reliable pattern.
        return deepLinkLandingPage(deepLinkScheme + "://auth-callback?" + paramName + "=" + encodedValue);
    }

    @PostMapping("/google/complete-registration")
    public ResponseEntity<RegisterResponse> completeGoogleRegistration(
            @RequestBody @Valid GoogleCompleteRegistrationRequest request
    ) {
        GooglePendingRegistrationStore.GoogleProfile profile = googlePendingRegistrationStore
                .consume(request.getRegisterCode())
                .orElseThrow(() -> new IllegalArgumentException("Kod je istekao ili je nevažeći. Pokušajte ponovo preko Google-a."));

        RegisterResponse response = authService.completeGoogleRegistration(
                profile.subject(), profile.email(), profile.firstName(), profile.lastName(),
                request.getRoleId(), request.getMobilePhone(),
                request.getPassword(), request.getConfirmPassword()
        );
        return ResponseEntity.ok(response);
    }

    /**
     * The page that hands a desktop sign-in back to the application.
     *
     * <p>The URL is substituted with {@code replace}, not {@code formatted}: the
     * stylesheet below is full of percentages, and a format string read
     * {@code 30% 20%} as conversions and threw on EVERY desktop response —
     * success and error alike — so the Electron Google flow ended in a 500 no
     * matter what happened upstream.
     */
    private ResponseEntity<String> deepLinkLandingPage(String deepLinkUrl) {
        String safeUrl = deepLinkUrl.replace("\"", "%22");
        String html = """
                <!DOCTYPE html>
                <html lang="sr">
                <head>
                  <meta charset="UTF-8">
                  <title>Marel</title>
                  <style>
                    :root { color-scheme: light; }
                    body {
                      font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif;
                      display: flex; align-items: center; justify-content: center;
                      height: 100vh; margin: 0;
                      background: radial-gradient(circle at 30% 20%, #eef1ff 0%, #f4f6fb 45%, #eef0f5 100%);
                    }
                    .card {
                      background: #fff; border-radius: 16px; padding: 40px 44px;
                      box-shadow: 0 10px 40px rgba(30, 40, 90, .08);
                      text-align: center; max-width: 360px;
                    }
                    .brand {
                      display: inline-flex; align-items: center; justify-content: center;
                      width: 40px; height: 40px; border-radius: 10px;
                      background: linear-gradient(135deg, #4c6ef5, #4263eb);
                      margin-bottom: 18px;
                    }
                    .spinner {
                      width: 22px; height: 22px; margin: 4px auto 18px;
                      border: 3px solid #e3e6f5; border-top-color: #4c6ef5;
                      border-radius: 50%; animation: spin 0.8s linear infinite;
                    }
                    @keyframes spin { to { transform: rotate(360deg); } }
                    h1 { font-size: 16px; font-weight: 600; color: #212529; margin: 0 0 6px; }
                    p { font-size: 13.5px; color: #868e96; margin: 0; line-height: 1.5; }
                    a { color: #4c6ef5; text-decoration: none; font-weight: 500; }
                    a:hover { text-decoration: underline; }
                  </style>
                  <script>
                    window.location.href = "__DEEP_LINK__";
                  </script>
                </head>
                <body>
                  <div class="card">
                    <div class="brand">
                      <svg width="16" height="16" viewBox="0 0 16 16" fill="none">
                        <rect x="1" y="8" width="3.5" height="7" rx="1" fill="white" opacity=".85"/>
                        <rect x="6.25" y="4" width="3.5" height="11" rx="1" fill="white"/>
                        <rect x="11.5" y="1" width="3.5" height="14" rx="1" fill="white" opacity=".7"/>
                      </svg>
                    </div>
                    <div class="spinner"></div>
                    <h1>Vraćanje u Marel aplikaciju</h1>
                    <p>
                      Ako se aplikacija nije automatski otvorila,
                      <a href="__DEEP_LINK__">kliknite ovde</a>.
                    </p>
                  </div>
                </body>
                </html>
                """.replace("__DEEP_LINK__", safeUrl);

        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_TYPE, "text/html; charset=UTF-8")
                .body(html);
    }

    @PostMapping("/google/exchange")
    public ResponseEntity<LoginResponse> googleExchange(
            @RequestBody @Valid GoogleExchangeRequest request,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse
    ) {
        Long userId = googleHandoffCodeStore.consume(request.getCode())
                .orElseThrow(() -> new IllegalArgumentException("Kod je istekao ili je nevažeći"));

        LoginResponse response = authService.issueTokensForUserId(
                userId,
                clientIp(httpRequest),
                userAgent(httpRequest)
        );
        // Google sign-in has no checkbox; it keeps the pre-flag behaviour (remembered).
        writeRefreshCookie(httpResponse, response.getRefreshToken(), true);
        return ResponseEntity.ok(response);
    }

    @PostMapping("/refresh")
    public ResponseEntity<LoginResponse> refresh(
            @RequestBody(required = false) RefreshTokenRequest request,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse
    ) {
        String refreshToken = resolveRefreshToken(request, httpRequest);
        LoginResponse response = authService.refresh(
                refreshToken,
                clientIp(httpRequest),
                userAgent(httpRequest)
        );
        // Rotation re-issues the SAME kind of cookie the session signed in with.
        writeRefreshCookie(httpResponse, response.getRefreshToken(), rememberChoiceFrom(httpRequest));
        return ResponseEntity.ok(response);
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(
            @RequestBody(required = false) RefreshTokenRequest request,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse
    ) {
        String refreshToken = resolveRefreshToken(request, httpRequest);
        authService.logout(refreshToken);
        clearRefreshCookie(httpResponse);
        return ResponseEntity.noContent().build();
    }

    private String clientIp(HttpServletRequest request) {
        String forwardedFor = request.getHeader("X-Forwarded-For");
        if (forwardedFor != null && !forwardedFor.isBlank()) {
            return forwardedFor.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }

    private String userAgent(HttpServletRequest request) {
        return request.getHeader("User-Agent");
    }

    private String resolveRefreshToken(RefreshTokenRequest request, HttpServletRequest httpRequest) {
        if (request != null && request.getRefreshToken() != null && !request.getRefreshToken().isBlank()) {
            return request.getRefreshToken();
        }

        Cookie[] cookies = httpRequest.getCookies();
        if (cookies != null) {
            for (Cookie cookie : cookies) {
                if (refreshTokenCookieName.equals(cookie.getName())
                        && cookie.getValue() != null
                        && !cookie.getValue().isBlank()) {
                    return cookie.getValue();
                }
            }
        }

        throw new IllegalArgumentException("Sesija je istekla. Prijavite se ponovo.");
    }

    /**
     * "Sačuvaj me prijavljenog".
     *
     * <p>Remembered (the default, and the only behaviour before the flag
     * existed): the refresh cookie carries Max-Age and survives browser
     * restarts for the configured TTL. Not remembered: NO Max-Age, so the
     * browser drops it when it closes and the next visit starts at the login.
     *
     * <p>The browser never tells the server which kind an incoming cookie was,
     * yet /refresh rotates the cookie and must re-issue the SAME kind. The
     * choice therefore travels in a companion HttpOnly cookie with the same
     * scope and lifetime — not in the refresh_tokens table, which would be a
     * schema change for one presentation bit.
     */
    private void writeRefreshCookie(HttpServletResponse response, String refreshToken, boolean remember) {
        ResponseCookie.ResponseCookieBuilder cookie = ResponseCookie.from(refreshTokenCookieName, refreshToken)
                .httpOnly(true)
                .secure(refreshTokenCookieSecure)
                .sameSite(refreshTokenCookieSameSite)
                .path("/api/auth");
        ResponseCookie.ResponseCookieBuilder choice = ResponseCookie.from(persistChoiceCookieName(), remember ? "1" : "0")
                .httpOnly(true)
                .secure(refreshTokenCookieSecure)
                .sameSite(refreshTokenCookieSameSite)
                .path("/api/auth");
        if (remember) {
            cookie.maxAge(refreshTokenTtlSeconds);
            choice.maxAge(refreshTokenTtlSeconds);
        }
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.build().toString());
        response.addHeader(HttpHeaders.SET_COOKIE, choice.build().toString());
    }

    private String persistChoiceCookieName() {
        return refreshTokenCookieName + "_persist";
    }

    /**
     * The remember choice the session was issued with. Absent means remembered:
     * every cookie written before this flag existed was persistent, and the
     * companion travels with the refresh cookie from the first sign-in on.
     */
    private boolean rememberChoiceFrom(HttpServletRequest httpRequest) {
        Cookie[] cookies = httpRequest.getCookies();
        if (cookies != null) {
            for (Cookie cookie : cookies) {
                if (persistChoiceCookieName().equals(cookie.getName())) {
                    return !"0".equals(cookie.getValue());
                }
            }
        }
        return true;
    }

    private void clearRefreshCookie(HttpServletResponse response) {
        for (String name : new String[] { refreshTokenCookieName, persistChoiceCookieName() }) {
            ResponseCookie cookie = ResponseCookie.from(name, "")
                    .httpOnly(true)
                    .secure(refreshTokenCookieSecure)
                    .sameSite(refreshTokenCookieSameSite)
                    .path("/api/auth")
                    .maxAge(0)
                    .build();
            response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
        }
    }
}
