package com.company.componentreport.config;

import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.oauth2.core.user.OAuth2User;

/** Who is signed in, for "started by" and "added by" columns. */
public final class CurrentUser {

    private CurrentUser() {}

    public record User(String name, String email) {}

    public static User get() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || auth.getPrincipal() == null || "anonymousUser".equals(auth.getPrincipal())) {
            return new User("Local developer", "local-dev@localhost");
        }
        if (auth.getPrincipal() instanceof OidcUser oidc) {
            String name = oidc.getFullName() != null ? oidc.getFullName() : oidc.getPreferredUsername();
            return new User(name != null ? name : oidc.getSubject(), oidc.getEmail());
        }
        if (auth.getPrincipal() instanceof OAuth2User user) {
            Object name = user.getAttribute("name");
            Object email = user.getAttribute("email");
            return new User(name != null ? name.toString() : user.getName(), email != null ? email.toString() : null);
        }
        return new User(auth.getName(), null);
    }

    /** True when a real person signed in through SSO (false for anonymous visitors and local dev). */
    public static boolean isSignedIn() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null
                && auth.isAuthenticated()
                && !(auth instanceof AnonymousAuthenticationToken);
    }

    public static String label() {
        User user = get();
        return user.email() != null ? user.email() : user.name();
    }
}
