package com.narvalo.photoservice.security;

import com.narvalo.photoservice.mapper.UserMapper;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtAudienceValidator;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

import java.util.Set;

/**
 * Verifies Google Sign-In ID tokens: RS256 signature against Google's published keys, issuer, audience (our OAuth
 * client id), expiry, and a verified email. The secret-free "ID token" flow is used, so no client secret is needed.
 * <p>
 * When no client id is configured the verifier is disabled and every call fails with
 * {@link IllegalStateException} (400), so the rest of the app works without Google configured.
 */
public class GoogleIdTokenVerifier {

    static final String GOOGLE_JWKS_URI = "https://www.googleapis.com/oauth2/v3/certs";
    static final Set<String> GOOGLE_ISSUERS = Set.of("accounts.google.com", "https://accounts.google.com");

    private final JwtDecoder decoder;

    GoogleIdTokenVerifier(JwtDecoder decoder) {
        this.decoder = decoder;
    }

    /** A verifier that checks tokens against Google's live signing keys. */
    public static GoogleIdTokenVerifier forClientId(String clientId) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(GOOGLE_JWKS_URI).build();
        decoder.setJwtValidator(validator(clientId));
        return new GoogleIdTokenVerifier(decoder);
    }

    /** A verifier for when Google sign-in isn't configured. */
    public static GoogleIdTokenVerifier disabled() {
        return new GoogleIdTokenVerifier(null);
    }

    /** Expiry/not-before, Google issuer and our client id as audience. */
    static OAuth2TokenValidator<Jwt> validator(String clientId) {
        return new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefault(),
                new JwtClaimValidator<Object>(JwtClaimNames.ISS,
                        issuer -> issuer != null && GOOGLE_ISSUERS.contains(issuer.toString())),
                new JwtAudienceValidator(clientId));
    }

    /**
     * @return the Google account the token proves the caller controls
     * @throws BadCredentialsException if the token is invalid, expired, not for this app, or the email is unverified
     * @throws IllegalStateException   if Google sign-in isn't configured
     */
    public GoogleIdentity verify(String idToken) {
        if (decoder == null) {
            throw new IllegalStateException("Google sign-in is not configured on this server");
        }
        Jwt jwt;
        try {
            jwt = decoder.decode(idToken);
        } catch (JwtException e) {
            throw new BadCredentialsException("Invalid Google ID token");
        }

        String email = jwt.getClaimAsString("email");
        if (email == null || email.isBlank() || !Boolean.TRUE.equals(jwt.getClaimAsBoolean("email_verified"))) {
            throw new BadCredentialsException("The Google account's email address is not verified");
        }
        return new GoogleIdentity(jwt.getSubject(), UserMapper.normalizeEmail(email), jwt.getClaimAsString("name"));
    }

    /**
     * @param subject stable Google account id ({@code sub}); unlike the email it never changes or gets reassigned
     * @param email   verified email, normalized like stored user emails
     * @param name    display name, may be null
     */
    public record GoogleIdentity(String subject, String email, String name) { }
}
