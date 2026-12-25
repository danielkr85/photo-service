package com.narvalo.photoservice.service;

import com.narvalo.photoservice.dto.request.GoogleLoginRequestDto;
import com.narvalo.photoservice.dto.request.LinkLoginRequestDto;
import com.narvalo.photoservice.dto.request.LoginRequestDto;
import com.narvalo.photoservice.dto.response.AccessTokenResponseDto;

import java.time.Duration;

/**
 * Service handling sign-in sessions: password, Google and link login, refresh-token rotation and logout.
 */
public interface AuthService {

    /**
     * @throws org.springframework.security.authentication.BadCredentialsException if the email/password pair is
     *         wrong or the user is disabled (deliberately indistinguishable)
     */
    AuthTokens login(LoginRequestDto request);

    /**
     * Signs in with a Google ID token. The user is found by their linked Google account, or else by email, in which
     * case the Google account is linked on this first sign-in. Users are never created here: an admin must add
     * the email first (no password needed).
     *
     * @throws org.springframework.security.authentication.BadCredentialsException if the token is invalid, or the
     *         email belongs to a user already linked to a different Google account
     * @throws com.narvalo.photoservice.exception.ForbiddenException if no user has that email or the user is
     *         disabled
     * @throws IllegalStateException if Google sign-in isn't configured
     */
    AuthTokens loginWithGoogle(GoogleLoginRequestDto request);

    /**
     * Signs in with a personal link, as often and on as many devices as wanted. The session lasts as long as the link:
     * it ends when the link expires, is cancelled or is replaced.
     *
     * @throws org.springframework.security.authentication.BadCredentialsException if the link is unknown (also:
     *         cancelled or replaced) or expired, or the user is disabled
     */
    AuthTokens loginWithLink(LinkLoginRequestDto request);

    /**
     * Exchanges a refresh token for a new access token and a new refresh token; the presented token is revoked.
     * Presenting an already-revoked token revokes every token from the same login.
     *
     * @throws org.springframework.security.authentication.BadCredentialsException if the token is missing,
     *         unknown, revoked, expired, belongs to a disabled user, or came from a link that isn't theirs any more
     */
    AuthTokens refresh(String refreshToken);

    /** Revokes the login the refresh token belongs to. Unknown or missing tokens are ignored. */
    void logout(String refreshToken);

    /**
     * Tokens produced by login and refresh. {@code refreshToken} is the raw value for the HttpOnly cookie and must
     * never be returned in a response body.
     */
    record AuthTokens(AccessTokenResponseDto accessToken, String refreshToken, Duration refreshTokenTtl) { }
}
