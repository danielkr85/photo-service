package com.narvalo.photoservice.security;

import com.jayway.jsonpath.JsonPath;
import com.narvalo.photoservice.TestcontainersConfiguration;
import com.narvalo.photoservice.entity.User;
import com.narvalo.photoservice.entity.UserRole;
import com.narvalo.photoservice.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Admin group management end to end: security rules, validation, uniqueness and membership against PostgreSQL. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("local")
class GroupIntegrationTest {

    private static final String PASSWORD = "integration-password";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    private MockMvc mockMvc;
    private String adminToken;
    private User alice;
    private User bob;

    @BeforeEach
    void setUp() throws Exception {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        TestDatabase.clear(context);
        saveUser("admin@example.com", "Admin", UserRole.ADMIN);
        alice = saveUser("alice@example.com", "Alice", UserRole.USER);
        bob = saveUser("bob@example.com", "Bob", UserRole.USER);
        adminToken = login("admin@example.com");
    }

    @Test
    void nonAdmin_cannotManageGroups() throws Exception {
        String userToken = login("alice@example.com");
        mockMvc.perform(get("/api/v1/admin/groups").header("Authorization", "Bearer " + userToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/admin/groups").header("Authorization", "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Family\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void createRenameSetMembersAndDelete() throws Exception {
        Number id = JsonPath.read(admin(post("/api/v1/admin/groups"), "{\"name\":\"  Family \",\"description\":\" \"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Family"))
                .andExpect(jsonPath("$.description").doesNotExist())
                .andExpect(jsonPath("$.members", hasSize(0)))
                .andReturn().getResponse().getContentAsString(), "$.id");

        admin(put("/api/v1/admin/groups/" + id + "/members"),
                "{\"userIds\":[" + bob.getId() + "," + alice.getId() + "]}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.members[0].displayName").value("Alice"))
                .andExpect(jsonPath("$.members[1].displayName").value("Bob"));

        admin(put("/api/v1/admin/groups/" + id), "{\"name\":\"Close family\",\"description\":\"Parents\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Close family"))
                .andExpect(jsonPath("$.members", hasSize(2)));

        admin(get("/api/v1/admin/groups"), null)
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].members", hasSize(2)));

        admin(delete("/api/v1/admin/groups/" + id), null).andExpect(status().isNoContent());
        admin(get("/api/v1/admin/groups/" + id), null).andExpect(status().isNotFound());
    }

    @Test
    void duplicateName_isRejectedCaseInsensitively() throws Exception {
        admin(post("/api/v1/admin/groups"), "{\"name\":\"Family\"}").andExpect(status().isCreated());
        admin(post("/api/v1/admin/groups"), "{\"name\":\"FAMILY\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("A group named 'FAMILY' already exists"));
    }

    @Test
    void invalidRequests_return400Or404() throws Exception {
        admin(post("/api/v1/admin/groups"), "{\"name\":\"\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields[0].field").value("name"));

        Number id = JsonPath.read(admin(post("/api/v1/admin/groups"), "{\"name\":\"Friends\"}")
                .andReturn().getResponse().getContentAsString(), "$.id");
        admin(put("/api/v1/admin/groups/" + id + "/members"), "{\"userIds\":[" + alice.getId() + ",999999]}")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("User not found with ID: 999999"));
        admin(put("/api/v1/admin/groups/424242/members"), "{\"userIds\":[]}").andExpect(status().isNotFound());
    }

    @Test
    void deletingAUser_removesTheirMemberships() throws Exception {
        Number id = JsonPath.read(admin(post("/api/v1/admin/groups"), "{\"name\":\"Family\"}")
                .andReturn().getResponse().getContentAsString(), "$.id");
        admin(put("/api/v1/admin/groups/" + id + "/members"), "{\"userIds\":[" + alice.getId() + "]}")
                .andExpect(status().isOk());

        admin(delete("/api/v1/admin/users/" + alice.getId()), null).andExpect(status().isNoContent());

        admin(get("/api/v1/admin/groups/" + id), null).andExpect(jsonPath("$.members", hasSize(0)));
    }

    private ResultActions admin(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request,
            String body) throws Exception {
        request.header("Authorization", "Bearer " + adminToken);
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        return mockMvc.perform(request);
    }

    private User saveUser(String email, String name, UserRole role) {
        return userRepository.save(User.builder()
                .email(email)
                .displayName(name)
                .passwordHash(passwordEncoder.encode(PASSWORD))
                .role(role)
                .enabled(true)
                .build());
    }

    private String login(String email) throws Exception {
        String body = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.accessToken");
    }
}
