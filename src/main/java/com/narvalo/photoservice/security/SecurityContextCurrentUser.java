package com.narvalo.photoservice.security;

import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

/**
 * {@link CurrentUser} backed by the access token in the {@code SecurityContext}; the token subject is the user id.
 */
@Component
public class SecurityContextCurrentUser implements CurrentUser {

    @Override
    public Long id() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication instanceof JwtAuthenticationToken jwt) {
            return Long.valueOf(jwt.getToken().getSubject());
        }
        throw new AuthenticationCredentialsNotFoundException("No authenticated user");
    }
}
