package com.narvalo.photoservice.service.impl;

import com.narvalo.photoservice.config.SecurityProperties;
import com.narvalo.photoservice.dto.request.LoginRequestDto;
import com.narvalo.photoservice.entity.RefreshToken;
import com.narvalo.photoservice.entity.User;
import com.narvalo.photoservice.entity.UserRole;
import com.narvalo.photoservice.repository.RefreshTokenRepository;
import com.narvalo.photoservice.repository.UserRepository;
import com.narvalo.photoservice.dto.request.GoogleLoginRequestDto;
import com.narvalo.photoservice.exception.ForbiddenException;
import com.narvalo.photoservice.security.GoogleIdTokenVerifier;
import com.narvalo.photoservice.security.GoogleIdTokenVerifier.GoogleIdentity;
import com.narvalo.photoservice.security.JwtTokenService;
import com.narvalo.photoservice.security.JwtTokenService.IssuedAccessToken;
import com.narvalo.photoservice.security.LoginAttemptThrottle;
import com.narvalo.photoservice.exception.TooManyRequestsException;
import com.narvalo.photoservice.security.RefreshTokens;
import com.narvalo.photoservice.service.AuthService.AuthTokens;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link AuthServiceImpl}.
 */
@ExtendWith(MockitoExtension.class)
class AuthServiceImplTest {

    private static final Instant NOW = Instant.parse("2024-01-01T12:00:00Z");
    private static final Clock FIXED_CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private static final Duration REFRESH_TTL = Duration.ofDays(14);
    private static final String PASSWORD = "correct-horse-battery";

    @Mock
    private UserRepository userRepository;

    @Mock
    private RefreshTokenRepository refreshTokenRepository;

    @Mock
    private JwtTokenService jwtTokenService;

    @Mock
    private GoogleIdTokenVerifier googleIdTokenVerifier;

    @Mock
    private LoginAttemptThrottle loginAttemptThrottle;

    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder(4);

    private AuthServiceImpl authService;

    private User user;

    @BeforeEach
    void setUp() {
        SecurityProperties properties = new SecurityProperties("unused", Duration.ofMinutes(15), REFRESH_TTL,
                Duration.ofDays(365), true,
                List.of(), new SecurityProperties.BootstrapAdmin(null, null), new SecurityProperties.Google(null),
                new SecurityProperties.RateLimit(20, 5, Duration.ofMinutes(15)));
        authService = new AuthServiceImpl(userRepository, refreshTokenRepository, passwordEncoder, jwtTokenService,
                googleIdTokenVerifier, loginAttemptThrottle, properties, FIXED_CLOCK);
        user = User.builder()
                .id(1L)
                .email("alice@example.com")
                .displayName("Alice")
                .passwordHash(passwordEncoder.encode(PASSWORD))
                .role(UserRole.USER)
                .enabled(true)
                .build();
    }

    @Test
    void login_validCredentials_issuesAccessTokenAndRefreshTokenInNewFamily() {
        when(userRepository.findByEmail("alice@example.com")).thenReturn(Optional.of(user));
        stubTokenIssuing();

        AuthTokens tokens = authService.login(new LoginRequestDto("  Alice@Example.COM ", PASSWORD));

        assertEquals("access-token", tokens.accessToken().getAccessToken());
        assertEquals("Bearer", tokens.accessToken().getTokenType());
        assertEquals(1L, tokens.accessToken().getUser().getId());
        assertEquals(REFRESH_TTL, tokens.refreshTokenTtl());

        RefreshToken saved = capturedSavedToken();
        assertEquals(RefreshTokens.hash(tokens.refreshToken()), saved.getTokenHash());
        assertNotEquals(tokens.refreshToken(), saved.getTokenHash());
        assertNotNull(saved.getFamilyId());
        assertEquals(NOW.plus(REFRESH_TTL), saved.getExpiresAt());
    }

    @Test
    void login_wrongPassword_throwsGenericError() {
        when(userRepository.findByEmail("alice@example.com")).thenReturn(Optional.of(user));

        BadCredentialsException ex = assertThrows(BadCredentialsException.class,
                () -> authService.login(new LoginRequestDto("alice@example.com", "wrong-password")));
        assertEquals(AuthServiceImpl.INVALID_CREDENTIALS, ex.getMessage());
        verify(refreshTokenRepository, never()).save(any());
    }

    @Test
    void login_unknownEmail_throwsSameGenericError() {
        when(userRepository.findByEmail("nobody@example.com")).thenReturn(Optional.empty());

        BadCredentialsException ex = assertThrows(BadCredentialsException.class,
                () -> authService.login(new LoginRequestDto("nobody@example.com", PASSWORD)));
        assertEquals(AuthServiceImpl.INVALID_CREDENTIALS, ex.getMessage());
    }

    @Test
    void login_success_clearsFailedAttemptsForNormalizedEmail() {
        when(userRepository.findByEmail("alice@example.com")).thenReturn(Optional.of(user));
        stubTokenIssuing();

        authService.login(new LoginRequestDto("  Alice@Example.COM ", PASSWORD));

        verify(loginAttemptThrottle).checkAllowed("alice@example.com");
        verify(loginAttemptThrottle).recordSuccess("alice@example.com");
        verify(loginAttemptThrottle, never()).recordFailure(anyString());
    }

    @Test
    void login_failure_isRecordedAgainstTheEmail_evenWhenUnknown() {
        when(userRepository.findByEmail("nobody@example.com")).thenReturn(Optional.empty());

        assertThrows(BadCredentialsException.class,
                () -> authService.login(new LoginRequestDto("nobody@example.com", PASSWORD)));

        verify(loginAttemptThrottle).recordFailure("nobody@example.com");
        verify(loginAttemptThrottle, never()).recordSuccess(anyString());
    }

    @Test
    void login_lockedEmail_isRefusedBeforeLookingUpTheUser_evenWithTheRightPassword() {
        doThrow(new TooManyRequestsException("locked", Duration.ofMinutes(10)))
                .when(loginAttemptThrottle).checkAllowed("alice@example.com");

        assertThrows(TooManyRequestsException.class,
                () -> authService.login(new LoginRequestDto("alice@example.com", PASSWORD)));

        verify(userRepository, never()).findByEmail(anyString());
        verify(refreshTokenRepository, never()).save(any());
    }

    @Test
    void login_disabledUser_throwsSameGenericError() {
        user.setEnabled(false);
        when(userRepository.findByEmail("alice@example.com")).thenReturn(Optional.of(user));

        BadCredentialsException ex = assertThrows(BadCredentialsException.class,
                () -> authService.login(new LoginRequestDto("alice@example.com", PASSWORD)));
        assertEquals(AuthServiceImpl.INVALID_CREDENTIALS, ex.getMessage());
    }

    @Test
    void loginWithGoogle_linkedAccount_issuesTokens() {
        user.setGoogleSubject("google-sub");
        googleSaysCallerIs("google-sub", "alice@example.com");
        when(userRepository.findByGoogleSubject("google-sub")).thenReturn(Optional.of(user));
        stubTokenIssuing();

        AuthTokens tokens = authService.loginWithGoogle(new GoogleLoginRequestDto("id-token"));

        assertEquals("access-token", tokens.accessToken().getAccessToken());
        verify(userRepository, never()).findByEmail(anyString());
    }

    @Test
    void loginWithGoogle_firstSignIn_linksGoogleAccountToUserWithSameEmail() {
        googleSaysCallerIs("google-sub", "alice@example.com");
        when(userRepository.findByGoogleSubject("google-sub")).thenReturn(Optional.empty());
        when(userRepository.findByEmail("alice@example.com")).thenReturn(Optional.of(user));
        when(userRepository.save(user)).thenReturn(user);
        stubTokenIssuing();

        authService.loginWithGoogle(new GoogleLoginRequestDto("id-token"));

        assertEquals("google-sub", user.getGoogleSubject());
        verify(userRepository).save(user);
    }

    @Test
    void loginWithGoogle_emailLinkedToDifferentGoogleAccount_isRejected() {
        user.setGoogleSubject("original-sub");
        googleSaysCallerIs("new-sub", "alice@example.com");
        when(userRepository.findByGoogleSubject("new-sub")).thenReturn(Optional.empty());
        when(userRepository.findByEmail("alice@example.com")).thenReturn(Optional.of(user));

        assertThrows(BadCredentialsException.class,
                () -> authService.loginWithGoogle(new GoogleLoginRequestDto("id-token")));
        assertEquals("original-sub", user.getGoogleSubject());
        verify(jwtTokenService, never()).issue(any());
    }

    @Test
    void loginWithGoogle_noUserWithThatEmail_isForbidden() {
        googleSaysCallerIs("google-sub", "stranger@gmail.com");
        when(userRepository.findByGoogleSubject("google-sub")).thenReturn(Optional.empty());
        when(userRepository.findByEmail("stranger@gmail.com")).thenReturn(Optional.empty());

        ForbiddenException ex = assertThrows(ForbiddenException.class,
                () -> authService.loginWithGoogle(new GoogleLoginRequestDto("id-token")));
        assertEquals("No account exists for stranger@gmail.com. Ask an administrator to add you.", ex.getMessage());
        verify(userRepository, never()).save(any());
    }

    @Test
    void loginWithGoogle_disabledUser_isForbidden() {
        user.setEnabled(false);
        user.setGoogleSubject("google-sub");
        googleSaysCallerIs("google-sub", "alice@example.com");
        when(userRepository.findByGoogleSubject("google-sub")).thenReturn(Optional.of(user));

        assertThrows(ForbiddenException.class,
                () -> authService.loginWithGoogle(new GoogleLoginRequestDto("id-token")));
        verify(jwtTokenService, never()).issue(any());
    }

    @Test
    void loginWithGoogle_invalidToken_propagatesBadCredentials() {
        when(googleIdTokenVerifier.verify("bad")).thenThrow(new BadCredentialsException("Invalid Google ID token"));

        assertThrows(BadCredentialsException.class,
                () -> authService.loginWithGoogle(new GoogleLoginRequestDto("bad")));
        verify(userRepository, never()).findByGoogleSubject(anyString());
    }

    @Test
    void refresh_activeToken_revokesItAndIssuesNewTokenInSameFamily() {
        RefreshToken current = storedToken("old-token", NOW.plus(Duration.ofDays(1)), null);
        when(refreshTokenRepository.findByTokenHash(RefreshTokens.hash("old-token"))).thenReturn(Optional.of(current));
        stubTokenIssuing();

        AuthTokens tokens = authService.refresh("old-token");

        assertEquals(NOW, current.getRevokedAt());
        assertNotEquals("old-token", tokens.refreshToken());
        RefreshToken issued = capturedSavedTokens().getLast();
        assertEquals("family-1", issued.getFamilyId());
        assertEquals(RefreshTokens.hash(tokens.refreshToken()), issued.getTokenHash());
    }

    @Test
    void refresh_revokedToken_revokesWholeFamily() {
        RefreshToken reused = storedToken("stolen-token", NOW.plus(Duration.ofDays(1)), NOW.minusSeconds(60));
        when(refreshTokenRepository.findByTokenHash(RefreshTokens.hash("stolen-token")))
                .thenReturn(Optional.of(reused));

        assertThrows(BadCredentialsException.class, () -> authService.refresh("stolen-token"));

        verify(refreshTokenRepository).revokeFamily("family-1", NOW);
        verify(jwtTokenService, never()).issue(any());
    }

    @Test
    void refresh_expiredToken_throwsWithoutRevokingFamily() {
        RefreshToken expired = storedToken("old-token", NOW, null);
        when(refreshTokenRepository.findByTokenHash(RefreshTokens.hash("old-token"))).thenReturn(Optional.of(expired));

        assertThrows(BadCredentialsException.class, () -> authService.refresh("old-token"));

        verify(refreshTokenRepository, never()).revokeFamily(anyString(), any());
    }

    @Test
    void refresh_disabledUser_throws() {
        user.setEnabled(false);
        RefreshToken current = storedToken("old-token", NOW.plus(Duration.ofDays(1)), null);
        when(refreshTokenRepository.findByTokenHash(RefreshTokens.hash("old-token"))).thenReturn(Optional.of(current));

        assertThrows(BadCredentialsException.class, () -> authService.refresh("old-token"));
    }

    @Test
    void refresh_missingOrUnknownToken_throws() {
        when(refreshTokenRepository.findByTokenHash(RefreshTokens.hash("unknown"))).thenReturn(Optional.empty());

        assertThrows(BadCredentialsException.class, () -> authService.refresh(null));
        assertThrows(BadCredentialsException.class, () -> authService.refresh(" "));
        assertThrows(BadCredentialsException.class, () -> authService.refresh("unknown"));
    }

    @Test
    void logout_knownToken_revokesItsFamily() {
        RefreshToken current = storedToken("token", NOW.plus(Duration.ofDays(1)), null);
        when(refreshTokenRepository.findByTokenHash(RefreshTokens.hash("token"))).thenReturn(Optional.of(current));

        authService.logout("token");

        verify(refreshTokenRepository).revokeFamily("family-1", NOW);
    }

    @Test
    void logout_missingOrUnknownToken_isNoOp() {
        when(refreshTokenRepository.findByTokenHash(RefreshTokens.hash("unknown"))).thenReturn(Optional.empty());

        authService.logout(null);
        authService.logout("unknown");

        verify(refreshTokenRepository, never()).revokeFamily(anyString(), any());
    }

    private void googleSaysCallerIs(String subject, String email) {
        when(googleIdTokenVerifier.verify("id-token")).thenReturn(new GoogleIdentity(subject, email, "Name"));
    }

    private void stubTokenIssuing() {
        when(jwtTokenService.issue(user)).thenReturn(new IssuedAccessToken("access-token", NOW.plusSeconds(900)));
        when(refreshTokenRepository.save(any(RefreshToken.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    private RefreshToken storedToken(String raw, Instant expiresAt, Instant revokedAt) {
        return RefreshToken.builder()
                .id(10L)
                .user(user)
                .tokenHash(RefreshTokens.hash(raw))
                .familyId("family-1")
                .createdAt(NOW.minus(Duration.ofDays(1)))
                .expiresAt(expiresAt)
                .revokedAt(revokedAt)
                .build();
    }

    private RefreshToken capturedSavedToken() {
        return capturedSavedTokens().getFirst();
    }

    private List<RefreshToken> capturedSavedTokens() {
        ArgumentCaptor<RefreshToken> captor = ArgumentCaptor.forClass(RefreshToken.class);
        verify(refreshTokenRepository, org.mockito.Mockito.atLeastOnce()).save(captor.capture());
        return captor.getAllValues();
    }
}
