package com.narvalo.photoservice.security;

import com.jayway.jsonpath.JsonPath;
import com.narvalo.photoservice.entity.User;
import com.narvalo.photoservice.entity.UserRole;
import com.narvalo.photoservice.repository.UserRepository;
import com.narvalo.photoservice.security.GoogleIdTokenVerifier.GoogleIdentity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import com.narvalo.photoservice.TestcontainersConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end Google sign-in through the real filter chain and database; only Google's token check is mocked.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("local")
class GoogleLoginIntegrationTest {

    @MockitoBean
    private GoogleIdTokenVerifier googleIdTokenVerifier;

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private UserRepository userRepository;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        TestDatabase.clear(context);
    }

    @Test
    void adminCreatedGoogleOnlyUser_signsInAndGetsLinked() throws Exception {
        Long userId = userRepository.save(User.builder()
                .email("pat@gmail.com").displayName("Pat").role(UserRole.USER).enabled(true).build()).getId();
        when(googleIdTokenVerifier.verify("good-token"))
                .thenReturn(new GoogleIdentity("google-sub-1", "pat@gmail.com", "Pat"));

        String body = googleLogin("good-token")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.email").value("pat@gmail.com"))
                .andExpect(jsonPath("$.user.googleLinked").value(true))
                .andExpect(jsonPath("$.user.passwordLogin").value(false))
                .andExpect(header().string("Set-Cookie", containsString("HttpOnly")))
                .andReturn().getResponse().getContentAsString();

        assertEquals("google-sub-1", userRepository.findById(userId).orElseThrow().getGoogleSubject());
        String accessToken = JsonPath.read(body, "$.accessToken");
        mockMvc.perform(get("/api/v1/users/me").header("Authorization", "Bearer " + accessToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(userId));
    }

    @Test
    void unknownGoogleUser_isForbiddenWithHelpfulMessage() throws Exception {
        when(googleIdTokenVerifier.verify("good-token"))
                .thenReturn(new GoogleIdentity("google-sub-2", "stranger@gmail.com", "Stranger"));

        googleLogin("good-token")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message")
                        .value("No account exists for stranger@gmail.com. Ask an administrator to add you."));
    }

    @Test
    void invalidGoogleToken_returns401() throws Exception {
        when(googleIdTokenVerifier.verify("bad-token"))
                .thenThrow(new BadCredentialsException("Invalid Google ID token"));

        googleLogin("bad-token")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Invalid Google ID token"));
    }

    @Test
    void missingIdToken_returns400() throws Exception {
        mockMvc.perform(post("/api/v1/auth/google").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields[0].field").value("idToken"));
    }

    private ResultActions googleLogin(String idToken) throws Exception {
        return mockMvc.perform(post("/api/v1/auth/google")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"idToken\":\"" + idToken + "\"}"));
    }
}
