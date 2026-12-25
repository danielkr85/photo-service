package com.narvalo.photoservice.controller;

import com.narvalo.photoservice.config.SecurityProperties;
import com.narvalo.photoservice.dto.request.GoogleLoginRequestDto;
import com.narvalo.photoservice.dto.request.LinkLoginRequestDto;
import com.narvalo.photoservice.dto.request.LoginRequestDto;
import com.narvalo.photoservice.dto.response.AccessTokenResponseDto;
import com.narvalo.photoservice.service.AuthService;
import com.narvalo.photoservice.service.AuthService.AuthTokens;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;

/**
 * REST controller for signing in and out. The refresh token only ever travels in an HttpOnly cookie scoped to
 * this controller's path; the access token is returned in the body.
 */
@RestController
@RequiredArgsConstructor
@RequestMapping(AuthController.BASE_PATH)
public class AuthController {

    static final String BASE_PATH = "/api/v1/auth";
    public static final String REFRESH_COOKIE = "refresh_token";

    private final AuthService authService;
    private final SecurityProperties properties;

    @PostMapping("/login")
    public ResponseEntity<AccessTokenResponseDto> login(@Valid @RequestBody LoginRequestDto request) {
        return withRefreshCookie(authService.login(request));
    }

    /** Exchanges a Google ID token for the same access token and refresh cookie as a password login. */
    @PostMapping("/google")
    public ResponseEntity<AccessTokenResponseDto> loginWithGoogle(@Valid @RequestBody GoogleLoginRequestDto request) {
        return withRefreshCookie(authService.loginWithGoogle(request));
    }

    /** Signs in with a personal link (albums-only accounts). A POST, so that link previews don't sign in. */
    @PostMapping("/link")
    public ResponseEntity<AccessTokenResponseDto> loginWithLink(@Valid @RequestBody LinkLoginRequestDto request) {
        return withRefreshCookie(authService.loginWithLink(request));
    }

    @PostMapping("/refresh")
    public ResponseEntity<AccessTokenResponseDto> refresh(
            @CookieValue(name = REFRESH_COOKIE, required = false) String refreshToken) {
        return withRefreshCookie(authService.refresh(refreshToken));
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(@CookieValue(name = REFRESH_COOKIE, required = false) String refreshToken) {
        authService.logout(refreshToken);
        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, refreshCookie("", Duration.ZERO).toString())
                .build();
    }

    private ResponseEntity<AccessTokenResponseDto> withRefreshCookie(AuthTokens tokens) {
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE,
                        refreshCookie(tokens.refreshToken(), tokens.refreshTokenTtl()).toString())
                .body(tokens.accessToken());
    }

    private ResponseCookie refreshCookie(String value, Duration maxAge) {
        return ResponseCookie.from(REFRESH_COOKIE, value)
                .httpOnly(true)
                .secure(properties.refreshCookieSecure())
                .sameSite("Strict")
                .path(BASE_PATH)
                .maxAge(maxAge)
                .build();
    }
}
