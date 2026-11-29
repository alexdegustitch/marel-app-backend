package com.aleksandarparipovic.marel_app;

import com.aleksandarparipovic.marel_app.common.GlobalExceptionHandler;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A refusal must reach the screen saying WHY. The director opening a payroll that
 * was not yet handed over used to read only "Nemate ovlašćenje za ovu akciju." —
 * which looks like a broken permission, not like a rule — because the handler
 * replaced every refusal's own sentence with that generic one.
 */
class AccessDeniedMessageTest {

    @SuppressWarnings("unchecked")
    private static String errorOf(AccessDeniedException ex) {
        ResponseEntity<?> response = new GlobalExceptionHandler().handleAccessDenied(ex);
        assertThat(response.getStatusCode().value()).isEqualTo(403);
        return (String) ((Map<String, Object>) response.getBody()).get("error");
    }

    @Test
    void ourOwnRefusalSaysWhy() {
        assertThat(errorOf(new AccessDeniedException("Obračun još nije predat.")))
                .isEqualTo("Obračun još nije predat.");
    }

    @Test
    void springsBareRefusalGetsTheGenericSentence() {
        assertThat(errorOf(new AccessDeniedException("Access Denied")))
                .isEqualTo("Nemate ovlašćenje za ovu akciju.");
        assertThat(errorOf(new AccessDeniedException("")))
                .isEqualTo("Nemate ovlašćenje za ovu akciju.");
    }
}
