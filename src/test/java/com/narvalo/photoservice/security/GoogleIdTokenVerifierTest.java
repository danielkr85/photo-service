package com.narvalo.photoservice.security;

import com.narvalo.photoservice.security.GoogleIdTokenVerifier.GoogleIdentity;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Tests {@link GoogleIdTokenVerifier}'s validation rules with tokens signed by a local RSA key standing in for
 * Google's (the production verifier only differs in fetching Google's public keys).
 */
class GoogleIdTokenVerifierTest {

    private static final String CLIENT_ID = "my-client.apps.googleusercontent.com";

    private static KeyPair googleKeys;
    private static KeyPair otherKeys;

    @BeforeAll
    static void generateKeys() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        googleKeys = generator.generateKeyPair();
        otherKeys = generator.generateKeyPair();
    }

    @Test
    void validToken_returnsIdentityWithNormalizedEmail() {
        GoogleIdentity identity = verifier().verify(token(googleKeys, claims -> { }));

        assertEquals("google-sub-123", identity.subject());
        assertEquals("person@gmail.com", identity.email());
        assertEquals("Pat Person", identity.name());
    }

    @Test
    void httpsIssuer_isAlsoAccepted() {
        verifier().verify(token(googleKeys, claims -> claims.issuer("https://accounts.google.com")));
    }

    @Test
    void tokenForAnotherApp_isRejected() {
        String token = token(googleKeys, claims -> claims.audience(java.util.List.of("someone-else.apps")));
        assertThrows(BadCredentialsException.class, () -> verifier().verify(token));
    }

    @Test
    void tokenFromAnotherIssuer_isRejected() {
        String token = token(googleKeys, claims -> claims.issuer("https://evil.example"));
        assertThrows(BadCredentialsException.class, () -> verifier().verify(token));
    }

    @Test
    void expiredToken_isRejected() {
        Instant past = Instant.now().minusSeconds(7200);
        String token = token(googleKeys, claims -> claims.issuedAt(past).expiresAt(past.plusSeconds(3600)));
        assertThrows(BadCredentialsException.class, () -> verifier().verify(token));
    }

    @Test
    void tokenSignedWithAnotherKey_isRejected() {
        String token = token(otherKeys, claims -> { });
        assertThrows(BadCredentialsException.class, () -> verifier().verify(token));
    }

    @Test
    void unverifiedEmail_isRejected() {
        String token = token(googleKeys, claims -> claims.claim("email_verified", false));
        BadCredentialsException ex = assertThrows(BadCredentialsException.class, () -> verifier().verify(token));
        assertEquals("The Google account's email address is not verified", ex.getMessage());
    }

    @Test
    void garbage_isRejected() {
        assertThrows(BadCredentialsException.class, () -> verifier().verify("not-a-jwt"));
    }

    @Test
    void disabledVerifier_failsWithIllegalState() {
        assertThrows(IllegalStateException.class, () -> GoogleIdTokenVerifier.disabled().verify("anything"));
    }

    private static GoogleIdTokenVerifier verifier() {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey((RSAPublicKey) googleKeys.getPublic()).build();
        decoder.setJwtValidator(GoogleIdTokenVerifier.validator(CLIENT_ID));
        return new GoogleIdTokenVerifier(decoder);
    }

    private static String token(KeyPair keys, Consumer<JwtClaimsSet.Builder> customizer) {
        RSAKey jwk = new RSAKey.Builder((RSAPublicKey) keys.getPublic())
                .privateKey((RSAPrivateKey) keys.getPrivate())
                .keyID("test-key")
                .build();
        NimbusJwtEncoder encoder = new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(jwk)));

        Instant now = Instant.now();
        JwtClaimsSet.Builder claims = JwtClaimsSet.builder()
                .issuer("accounts.google.com")
                .audience(java.util.List.of(CLIENT_ID))
                .subject("google-sub-123")
                .issuedAt(now)
                .expiresAt(now.plusSeconds(3600))
                .claim("email", "Person@Gmail.com")
                .claim("email_verified", true)
                .claim("name", "Pat Person");
        customizer.accept(claims);
        JwsHeader header = JwsHeader.with(SignatureAlgorithm.RS256).keyId("test-key").build();
        return encoder.encode(JwtEncoderParameters.from(header, claims.build())).getTokenValue();
    }
}
