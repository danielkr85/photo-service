package com.narvalo.photoservice.security;

import com.jayway.jsonpath.JsonPath;
import com.narvalo.photoservice.controller.AuthController;
import com.narvalo.photoservice.entity.User;
import com.narvalo.photoservice.entity.UserRole;
import com.narvalo.photoservice.repository.RefreshTokenRepository;
import com.narvalo.photoservice.repository.UserRepository;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import com.narvalo.photoservice.TestcontainersConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.Instant;
import java.util.List;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end tests of the security filter chain, login, refresh-token rotation and logout against the real
 * application context (local profile, Testcontainers PostgreSQL).
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("local")
class SecurityIntegrationTest {

    private static final String ADMIN_EMAIL = "admin@example.com";
    private static final String USER_EMAIL = "user@example.com";
    private static final String PASSWORD = "integration-password";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RefreshTokenRepository refreshTokenRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JwtEncoder jwtEncoder;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        TestDatabase.clear(context);
        saveUser(ADMIN_EMAIL, UserRole.ADMIN, true);
        saveUser(USER_EMAIL, UserRole.USER, true);
    }

    @Test
    void protectedEndpoint_withoutToken_returns401InStandardFormat() throws Exception {
        mockMvc.perform(get("/api/v1/users/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.error").value("Unauthorized"))
                .andExpect(jsonPath("$.message").value("Authentication is required"))
                .andExpect(jsonPath("$.path").value("/api/v1/users/me"));
    }

    @Test
    void healthEndpoint_isPublic_butOtherActuatorEndpointsAreNot() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
        mockMvc.perform(get("/actuator/env"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void login_validCredentials_returnsAccessTokenAndHardenedRefreshCookie() throws Exception {
        MvcResult result = login(USER_EMAIL, PASSWORD)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.user.email").value(USER_EMAIL))
                .andExpect(jsonPath("$.refreshToken").doesNotExist())
                .andExpect(header().string("Set-Cookie", containsString("HttpOnly")))
                .andExpect(header().string("Set-Cookie", containsString("Secure")))
                .andExpect(header().string("Set-Cookie", containsString("SameSite=Strict")))
                .andExpect(header().string("Set-Cookie", containsString("Path=/api/v1/auth")))
                .andReturn();

        mockMvc.perform(get("/api/v1/users/me").header("Authorization", bearer(accessToken(result))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(USER_EMAIL))
                .andExpect(jsonPath("$.passwordHash").doesNotExist());
    }

    @Test
    void login_wrongPasswordUnknownEmailOrDisabledUser_allReturnSame401() throws Exception {
        saveUser("disabled@example.com", UserRole.USER, false);

        for (String[] credentials : List.of(
                new String[] {USER_EMAIL, "wrong-password"},
                new String[] {"nobody@example.com", PASSWORD},
                new String[] {"disabled@example.com", PASSWORD})) {
            login(credentials[0], credentials[1])
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.message").value("Invalid email or password"));
        }
    }

    @Test
    void login_repeatedFailures_lockTheEmail_evenForTheRightPassword() throws Exception {
        for (int i = 0; i < 5; i++) {
            login(USER_EMAIL, "wrong-password").andExpect(status().isUnauthorized());
        }

        login(USER_EMAIL, PASSWORD)
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "900"))
                .andExpect(jsonPath("$.status").value(429))
                .andExpect(jsonPath("$.error").value("Too Many Requests"))
                .andExpect(jsonPath("$.message").value("Too many failed sign-in attempts. Try again in 15 minutes."));

        // Other accounts are unaffected
        login(ADMIN_EMAIL, PASSWORD).andExpect(status().isOk());
    }

    @Test
    void authEndpoints_areRateLimitedPerClientAddress() throws Exception {
        for (int i = 0; i < 20; i++) {
            mockMvc.perform(post("/api/v1/auth/refresh")).andExpect(status().isUnauthorized());
        }

        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + USER_EMAIL + "\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andExpect(jsonPath("$.message").value("Too many requests. Please wait a minute and try again."))
                .andExpect(jsonPath("$.path").value("/api/v1/auth/login"));

        // Another client is unaffected, and so are non-auth endpoints
        mockMvc.perform(post("/api/v1/auth/refresh").with(request -> {
            request.setRemoteAddr("192.0.2.10");
            return request;
        })).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/users/me")).andExpect(status().isUnauthorized());
    }

    @Test
    void refresh_rotatesToken_andReusingOldTokenRevokesTheWholeLogin() throws Exception {
        String firstRefresh = refreshCookie(login(USER_EMAIL, PASSWORD).andReturn());

        MvcResult refreshed = mockMvc.perform(post("/api/v1/auth/refresh").cookie(cookie(firstRefresh)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").exists())
                .andReturn();
        String secondRefresh = refreshCookie(refreshed);
        assertNotEquals(firstRefresh, secondRefresh);

        // Replaying the rotated-out token looks like theft: it fails and kills the newer token too
        mockMvc.perform(post("/api/v1/auth/refresh").cookie(cookie(firstRefresh)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Invalid or expired refresh token"));
        mockMvc.perform(post("/api/v1/auth/refresh").cookie(cookie(secondRefresh)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void refresh_withoutCookie_returns401() throws Exception {
        mockMvc.perform(post("/api/v1/auth/refresh"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void logout_clearsCookieAndRevokesRefreshToken() throws Exception {
        String refresh = refreshCookie(login(USER_EMAIL, PASSWORD).andReturn());

        mockMvc.perform(post("/api/v1/auth/logout").cookie(cookie(refresh)))
                .andExpect(status().isNoContent())
                .andExpect(header().string("Set-Cookie", containsString("Max-Age=0")));
        mockMvc.perform(post("/api/v1/auth/refresh").cookie(cookie(refresh)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void adminEndpoints_requireAdminRole() throws Exception {
        String userToken = accessToken(login(USER_EMAIL, PASSWORD).andReturn());
        String adminToken = accessToken(login(ADMIN_EMAIL, PASSWORD).andReturn());

        mockMvc.perform(get("/api/v1/admin/users").header("Authorization", bearer(userToken)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.message").value("Access denied"));
        mockMvc.perform(get("/api/v1/admin/users").header("Authorization", bearer(adminToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));
    }

    @Test
    void admin_createsUserWhoCanThenLogIn() throws Exception {
        String adminToken = accessToken(login(ADMIN_EMAIL, PASSWORD).andReturn());

        mockMvc.perform(post("/api/v1/admin/users")
                        .header("Authorization", bearer(adminToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"New@Example.com","displayName":"New","password":"new-user-password",
                                 "role":"USER"}"""))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value("new@example.com"));

        login("new@example.com", "new-user-password").andExpect(status().isOk());
    }

    @Test
    void tamperedToken_returns401() throws Exception {
        String token = accessToken(login(USER_EMAIL, PASSWORD).andReturn());
        int signatureStart = token.lastIndexOf('.') + 1;
        char original = token.charAt(signatureStart + 5);
        String tampered = token.substring(0, signatureStart + 5) + (original == 'A' ? 'B' : 'A')
                + token.substring(signatureStart + 6);

        mockMvc.perform(get("/api/v1/users/me").header("Authorization", bearer(tampered)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Invalid or expired access token"));
    }

    @Test
    void expiredToken_returns401() throws Exception {
        Instant past = Instant.now().minusSeconds(3600);
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(JwtTokenService.ISSUER)
                .subject("1")
                .issuedAt(past)
                .expiresAt(past.plusSeconds(900))
                .claim(JwtTokenService.ROLES_CLAIM, List.of("USER"))
                .build();
        String expired = jwtEncoder.encode(JwtEncoderParameters.from(
                JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();

        mockMvc.perform(get("/api/v1/users/me").header("Authorization", bearer(expired)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void corsPreflight_allowsConfiguredOriginWithCredentials_andRejectsOthers() throws Exception {
        mockMvc.perform(options("/api/v1/users/me")
                        .header("Origin", "http://localhost:4200")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:4200"))
                .andExpect(header().string("Access-Control-Allow-Credentials", "true"));

        mockMvc.perform(options("/api/v1/users/me")
                        .header("Origin", "https://evil.example")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isForbidden());
    }

    private void saveUser(String email, UserRole role, boolean enabled) {
        userRepository.save(User.builder()
                .email(email)
                .displayName(email)
                .passwordHash(passwordEncoder.encode(PASSWORD))
                .role(role)
                .enabled(enabled)
                .build());
    }

    private org.springframework.test.web.servlet.ResultActions login(String email, String password) throws Exception {
        return mockMvc.perform(post("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}"));
    }

    private static String accessToken(MvcResult result) throws Exception {
        return JsonPath.read(result.getResponse().getContentAsString(), "$.accessToken");
    }

    private static String refreshCookie(MvcResult result) {
        Cookie cookie = result.getResponse().getCookie(AuthController.REFRESH_COOKIE);
        assertNotNull(cookie, "refresh cookie not set");
        return cookie.getValue();
    }

    private static Cookie cookie(String value) {
        return new Cookie(AuthController.REFRESH_COOKIE, value);
    }

    private static String bearer(String token) {
        return "Bearer " + token;
    }
}
