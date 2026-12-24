package com.narvalo.photoservice.security;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

import javax.crypto.SecretKey;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * Short-lived proof that a user entered their PIN, sent in the {@link #HEADER} header next to the access token.
 * Signed with the same key as access tokens but under its own issuer, so neither can stand in for the other. The
 * client keeps it in memory only: reloading the page locks sensitive items again.
 */
public class UnlockTokens {

    public static final String HEADER = "X-Unlock-Token";
    public static final Duration TTL = Duration.ofMinutes(10);
    private static final String ISSUER = "photo-service-unlock";

    private final JwtEncoder encoder;
    private final NimbusJwtDecoder decoder;
    private final Clock clock;

    public UnlockTokens(SecretKey key, Clock clock) {
        this.clock = clock;
        this.encoder = new NimbusJwtEncoder(new ImmutableSecret<>(key));
        this.decoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
        // No clock skew allowance (60 s by default): this service issues and checks the token itself.
        JwtTimestampValidator timestamps = new JwtTimestampValidator(Duration.ZERO);
        timestamps.setClock(clock);
        this.decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(timestamps, new JwtIssuerValidator(ISSUER)));
    }

    public Issued issue(long userId) {
        Instant now = clock.instant();
        Instant expiresAt = now.plus(TTL);
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(ISSUER)
                .subject(Long.toString(userId))
                .issuedAt(now)
                .expiresAt(expiresAt)
                .build();
        String token = encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
        return new Issued(token, expiresAt);
    }

    /** Whether {@code token} is a current unlock of this very user. */
    public boolean isValid(String token, long userId) {
        if (token == null || token.isBlank()) {
            return false;
        }
        try {
            return Long.toString(userId).equals(decoder.decode(token).getSubject());
        } catch (JwtException e) {
            return false;
        }
    }

    public record Issued(String token, Instant expiresAt) { }
}
