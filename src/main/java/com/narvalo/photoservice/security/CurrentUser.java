package com.narvalo.photoservice.security;

/**
 * The authenticated caller. Services depend on this instead of the {@code SecurityContext} so tests can mock it.
 */
public interface CurrentUser {

    /**
     * @return the id of the authenticated user
     * @throws org.springframework.security.authentication.AuthenticationCredentialsNotFoundException if there is
     *         no authenticated user
     */
    Long id();

    /** Whether the caller has the ADMIN role (from the access token). */
    boolean isAdmin();

    /** USER or ADMIN: has the library, a PIN and albums of their own. False for ALBUM_VIEWER. */
    boolean isMember();

    /** Whether the request carries a current unlock token of the caller: they entered their PIN minutes ago. */
    boolean unlocked();
}
