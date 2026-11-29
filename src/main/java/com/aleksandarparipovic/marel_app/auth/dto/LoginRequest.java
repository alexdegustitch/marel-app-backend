package com.aleksandarparipovic.marel_app.auth.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class LoginRequest {

    @NotBlank(message = "Korisničko ime je obavezno.")
    private String username;

    @NotBlank(message = "Lozinka je obavezna.")
    private String password;

    /**
     * "Sačuvaj me prijavljenog". True (or absent, for older clients) keeps the
     * refresh cookie for its full TTL; false makes it a session cookie that
     * dies with the browser.
     */
    private Boolean rememberMe;
}
