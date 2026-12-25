package com.narvalo.photoservice.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;
import java.util.List;

/**
 * Security settings under {@code app.security}.
 *
 * @param jwtSecret            HMAC key for access tokens, at least 32 bytes; from {@code APP_JWT_SECRET}
 * @param accessTokenTtl       lifetime of an access token
 * @param refreshTokenTtl      lifetime of a refresh token (renewed on every rotation)
 * @param linkTtl              how long a personal sign-in link works, and the sessions started with it
 * @param refreshCookieSecure  whether the refresh cookie carries the {@code Secure} attribute
 * @param corsAllowedOrigins   browser origins allowed to call the API with credentials
 * @param bootstrapAdmin       admin created at startup when no admin exists; ignored if email or password is blank
 * @param google               Google sign-in; disabled while {@code clientId} is blank
 * @param rateLimit            brute-force protection for the {@code /api/v1/auth} endpoints
 */
@ConfigurationProperties("app.security")
public record SecurityProperties(
        String jwtSecret,
        @DefaultValue("15m") Duration accessTokenTtl,
        @DefaultValue("14d") Duration refreshTokenTtl,
        @DefaultValue("365d") Duration linkTtl,
        @DefaultValue("true") boolean refreshCookieSecure,
        @DefaultValue List<String> corsAllowedOrigins,
        @DefaultValue BootstrapAdmin bootstrapAdmin,
        @DefaultValue Google google,
        @DefaultValue RateLimit rateLimit) {

    /**
     * @param authRequestsPerMinute requests one client IP may make to {@code /api/v1/auth/**} per minute
     * @param maxFailedLogins       consecutive failed password logins for one email before it is locked
     * @param loginLockout          how long the lock lasts (also the window in which failures are counted)
     */
    public record RateLimit(
            @DefaultValue("20") int authRequestsPerMinute,
            @DefaultValue("5") int maxFailedLogins,
            @DefaultValue("15m") Duration loginLockout) {
    }

    /** @param clientId OAuth 2.0 web client id from Google Cloud ({@code APP_GOOGLE_CLIENT_ID}) */
    public record Google(String clientId) {
        public boolean isConfigured() {
            return clientId != null && !clientId.isBlank();
        }
    }

    public record BootstrapAdmin(String email, String password) {
        public boolean isConfigured() {
            return email != null && !email.isBlank() && password != null && !password.isBlank();
        }
    }
}
