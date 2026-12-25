package com.narvalo.photoservice.service.impl;

import com.narvalo.photoservice.config.SecurityProperties;
import com.narvalo.photoservice.dto.request.GoogleLoginRequestDto;
import com.narvalo.photoservice.dto.request.LinkLoginRequestDto;
import com.narvalo.photoservice.dto.request.LoginRequestDto;
import com.narvalo.photoservice.dto.response.AccessTokenResponseDto;
import com.narvalo.photoservice.entity.RefreshToken;
import com.narvalo.photoservice.entity.User;
import com.narvalo.photoservice.exception.ForbiddenException;
import com.narvalo.photoservice.mapper.UserMapper;
import com.narvalo.photoservice.repository.RefreshTokenRepository;
import com.narvalo.photoservice.repository.UserRepository;
import com.narvalo.photoservice.security.GoogleIdTokenVerifier;
import com.narvalo.photoservice.security.GoogleIdTokenVerifier.GoogleIdentity;
import com.narvalo.photoservice.security.JwtTokenService;
import com.narvalo.photoservice.security.JwtTokenService.IssuedAccessToken;
import com.narvalo.photoservice.security.LoginAttemptThrottle;
import com.narvalo.photoservice.security.RefreshTokens;
import com.narvalo.photoservice.security.SignInLinks;
import com.narvalo.photoservice.service.AuthService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Implementation of the auth service.
 */
@Service
@RequiredArgsConstructor
@Slf4j
@Transactional(readOnly = true)
public class AuthServiceImpl implements AuthService {

    static final String INVALID_CREDENTIALS = "Invalid email or password";
    static final String INVALID_LINK = "This link doesn't work any more. Ask for a new one.";
    static final String INVALID_REFRESH_TOKEN = "Invalid or expired refresh token";

    private final UserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenService jwtTokenService;
    private final GoogleIdTokenVerifier googleIdTokenVerifier;
    private final LoginAttemptThrottle loginAttemptThrottle;
    private final SecurityProperties properties;
    private final Clock clock;

    /** Checked against when the email is unknown, so response time doesn't reveal which emails exist. */
    private volatile String dummyPasswordHash;

    @Override
    @Transactional
    public AuthTokens login(LoginRequestDto request) {
        String email = UserMapper.normalizeEmail(request.getEmail());
        loginAttemptThrottle.checkAllowed(email); // locked: 429 without even checking the password

        User user = userRepository.findByEmail(email).orElse(null);
        String hash = user != null && user.getPasswordHash() != null ? user.getPasswordHash() : dummyPasswordHash();
        boolean passwordMatches = passwordEncoder.matches(request.getPassword(), hash);

        if (user == null || user.getPasswordHash() == null || !passwordMatches || !user.isEnabled()) {
            String who = user != null ? "user " + user.getId() : "an unknown email";
            log.info("Failed login attempt for {}", who);
            if (loginAttemptThrottle.recordFailure(email)) {
                log.warn("Password sign-in locked for {} after repeated failures", who);
            }
            throw new BadCredentialsException(INVALID_CREDENTIALS);
        }

        loginAttemptThrottle.recordSuccess(email);
        log.info("User {} logged in", user.getId());
        return issueTokens(user, UUID.randomUUID().toString(), null);
    }

    @Override
    @Transactional
    public AuthTokens loginWithGoogle(GoogleLoginRequestDto request) {
        GoogleIdentity google = googleIdTokenVerifier.verify(request.getIdToken());

        User user = userRepository.findByGoogleSubject(google.subject())
                .orElseGet(() -> linkByEmail(google));
        if (!user.isEnabled()) {
            log.info("Google sign-in rejected for disabled user {}", user.getId());
            throw new ForbiddenException("This account is disabled");
        }

        log.info("User {} logged in with Google", user.getId());
        return issueTokens(user, UUID.randomUUID().toString(), null);
    }

    @Override
    @Transactional
    public AuthTokens loginWithLink(LinkLoginRequestDto request) {
        User user = userRepository.findByLinkTokenHash(SignInLinks.hash(request.token().strip()))
                .filter(u -> u.isEnabled() && u.getLinkExpiresAt().isAfter(clock.instant()))
                .orElseThrow(() -> new BadCredentialsException(INVALID_LINK));
        log.info("User {} logged in with their link", user.getId());
        return issueTokens(user, UUID.randomUUID().toString(), user.getLinkTokenHash());
    }

    /** First Google sign-in: attach the Google account to the user an admin created with the same email. */
    private User linkByEmail(GoogleIdentity google) {
        User user = userRepository.findByEmail(google.email())
                .orElseThrow(() -> new ForbiddenException("No account exists for " + google.email()
                        + ". Ask an administrator to add you."));
        if (user.getGoogleSubject() != null) {
            // The email now belongs to a different Google account than the one linked: don't let it take over
            log.warn("Google sign-in rejected for user {}: email is linked to a different Google account",
                    user.getId());
            throw new BadCredentialsException("This email is linked to a different Google account");
        }
        user.setGoogleSubject(google.subject());
        log.info("Linked Google account to user {}", user.getId());
        return userRepository.save(user);
    }

    @Override
    @Transactional(noRollbackFor = BadCredentialsException.class) // keep the family revocation on reuse
    public AuthTokens refresh(String refreshToken) {
        if (refreshToken == null || refreshToken.isBlank()) {
            throw new BadCredentialsException(INVALID_REFRESH_TOKEN);
        }
        Instant now = clock.instant();
        RefreshToken current = refreshTokenRepository.findByTokenHash(RefreshTokens.hash(refreshToken))
                .orElseThrow(() -> new BadCredentialsException(INVALID_REFRESH_TOKEN));

        if (current.isRevoked()) {
            int revoked = refreshTokenRepository.revokeFamily(current.getFamilyId(), now);
            log.warn("Revoked refresh token reused for user {}; revoked {} active token(s) from that login",
                    current.getUser().getId(), revoked);
            throw new BadCredentialsException(INVALID_REFRESH_TOKEN);
        }
        User user = current.getUser();
        if (current.isExpired(now) || !user.isEnabled()) {
            throw new BadCredentialsException(INVALID_REFRESH_TOKEN);
        }

        String link = current.getLinkTokenHash();
        if (link != null && !Objects.equals(link, user.getLinkTokenHash())) {
            throw new BadCredentialsException(INVALID_REFRESH_TOKEN); // the link was cancelled or replaced
        }

        current.setRevokedAt(now);
        refreshTokenRepository.save(current);
        log.debug("Rotated refresh token for user {}", user.getId());
        return issueTokens(user, current.getFamilyId(), link);
    }

    @Override
    @Transactional
    public void logout(String refreshToken) {
        if (refreshToken == null || refreshToken.isBlank()) {
            return;
        }
        refreshTokenRepository.findByTokenHash(RefreshTokens.hash(refreshToken)).ifPresent(token -> {
            refreshTokenRepository.revokeFamily(token.getFamilyId(), clock.instant());
            log.info("User {} logged out", token.getUser().getId());
        });
    }

    /** @param linkTokenHash the link the session was started with, or null: it then lasts as long as the link does */
    private AuthTokens issueTokens(User user, String familyId, String linkTokenHash) {
        Instant now = clock.instant();
        Duration ttl = linkTokenHash != null
                ? Duration.between(now, user.getLinkExpiresAt()) : properties.refreshTokenTtl();
        String rawRefreshToken = RefreshTokens.generate();
        refreshTokenRepository.save(RefreshToken.builder()
                .user(user)
                .tokenHash(RefreshTokens.hash(rawRefreshToken))
                .familyId(familyId)
                .linkTokenHash(linkTokenHash)
                .createdAt(now)
                .expiresAt(now.plus(ttl))
                .build());

        IssuedAccessToken accessToken = jwtTokenService.issue(user);
        AccessTokenResponseDto body = AccessTokenResponseDto.builder()
                .accessToken(accessToken.token())
                .expiresAt(accessToken.expiresAt())
                .user(UserMapper.toResponse(user))
                .build();
        return new AuthTokens(body, rawRefreshToken, ttl);
    }

    private String dummyPasswordHash() {
        if (dummyPasswordHash == null) {
            dummyPasswordHash = passwordEncoder.encode(UUID.randomUUID().toString());
        }
        return dummyPasswordHash;
    }
}
