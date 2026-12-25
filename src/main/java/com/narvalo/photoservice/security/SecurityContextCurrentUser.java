package com.narvalo.photoservice.security;

import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * {@link CurrentUser} backed by the access token in the {@code SecurityContext}; the token subject is the user id.
 */
@Component
@RequiredArgsConstructor
public class SecurityContextCurrentUser implements CurrentUser {

    private final UnlockTokens unlockTokens;

    @Override
    public Long id() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication instanceof JwtAuthenticationToken jwt) {
            return Long.valueOf(jwt.getToken().getSubject());
        }
        throw new AuthenticationCredentialsNotFoundException("No authenticated user");
    }

    @Override
    public boolean isAdmin() {
        return hasRole("ROLE_ADMIN");
    }

    @Override
    public boolean isMember() {
        return isAdmin() || hasRole("ROLE_USER");
    }

    private static boolean hasRole(String role) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.getAuthorities().stream()
                .anyMatch(authority -> role.equals(authority.getAuthority()));
    }

    @Override
    public boolean unlocked() {
        // Someone made an ALBUM_VIEWER may still hold a token from before.
        return isMember() && RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes
                && unlockTokens.isValid(attributes.getRequest().getHeader(UnlockTokens.HEADER), id());
    }
}
