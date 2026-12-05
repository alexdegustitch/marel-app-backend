package com.aleksandarparipovic.marel_app.display_name;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Locale;

/**
 * The viewer's role, read from the security context. Static on purpose: the
 * Criteria field mappers that need it for an EXISTS arm are plain objects, not
 * beans. {@link DisplayNameService} reads through here too, so there is one
 * definition of "whose names".
 */
public final class ViewerRoles {

    private static final String ROLE_PREFIX = "ROLE_";

    private ViewerRoles() {
    }

    /** Lowercase-canonical role_name, or null outside an authenticated request. */
    public static String current() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()) {
            return null;
        }
        for (GrantedAuthority authority : authentication.getAuthorities()) {
            String name = authority.getAuthority();
            if (name.startsWith(ROLE_PREFIX)) {
                return name.substring(ROLE_PREFIX.length()).toLowerCase(Locale.ROOT);
            }
        }
        return null;
    }

    /** Never null: '' outside an authenticated request, which matches no override. */
    public static String currentOrEmpty() {
        String role = current();
        return role == null ? "" : role;
    }
}
