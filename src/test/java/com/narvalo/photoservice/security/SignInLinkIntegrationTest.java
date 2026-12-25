package com.narvalo.photoservice.security;

import com.jayway.jsonpath.JsonPath;
import com.narvalo.photoservice.IntegrationTest;
import com.narvalo.photoservice.controller.AuthController;
import com.narvalo.photoservice.entity.User;
import com.narvalo.photoservice.entity.UserRole;
import com.narvalo.photoservice.repository.UserRepository;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Personal links: signing in without a password, only into albums, until the link expires, is cancelled or replaced. */
@IntegrationTest
class SignInLinkIntegrationTest {

    private static final String PASSWORD = "integration-password";

    @Autowired private WebApplicationContext context;
    @Autowired private UserRepository userRepository;
    @Autowired private PasswordEncoder passwordEncoder;

    private MockMvc mockMvc;
    private String admin;
    private String member;
    private String album;

    @BeforeEach
    void setUp() throws Exception {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        TestDatabase.clear(context);
        saveUser("admin@example.com", UserRole.ADMIN);
        saveUser("member@example.com", UserRole.USER);
        admin = login("admin@example.com");
        member = login("member@example.com");
        album = createAlbum(member);
    }

    @Test
    void guest_opensTheAlbumWithTheLink_onEveryDevice_andNothingElse() throws Exception {
        createAlbum(member); // not shared
        Guest guest = addGuest("  Grandma ");
        assertThat(guest.token()).matches("[0-9a-f]{48}");
        assertThat(guest.expiresAt()).isBetween(Instant.now().plus(Duration.ofDays(364)),
                Instant.now().plus(Duration.ofDays(366)));

        for (int device = 0; device < 2; device++) {
            Session session = open(guest.token());
            call(get("/api/v1/albums"), session.access()).andExpect(jsonPath("$", hasSize(1)))
                    .andExpect(jsonPath("$[0].id").value(album));
            call(get("/api/v1/albums/" + album), session.access()).andExpect(status().isOk())
                    .andExpect(jsonPath("$.canEdit").value(false));
            call(get("/api/v1/media/days"), session.access()).andExpect(status().isForbidden());
            call(get("/api/v1/admin/users"), session.access()).andExpect(status().isForbidden());
            call(get("/api/v1/users/me"), session.access())
                    .andExpect(jsonPath("$.displayName").value("Grandma"))
                    .andExpect(jsonPath("$.email").value((Object) null))
                    .andExpect(jsonPath("$.role").value("ALBUM_VIEWER"));
        }
    }

    @Test
    void session_lastsAsLongAsTheLink() throws Exception {
        Session session = open(addGuest("Grandma").token());
        assertThat(session.cookie().getMaxAge()).isGreaterThan((int) Duration.ofDays(364).toSeconds());
        assertThat(refresh(session.cookie(), 200).getMaxAge()).isGreaterThan((int) Duration.ofDays(364).toSeconds());
    }

    @Test
    void cancelling_endsTheLinkAndItsSessions() throws Exception {
        Guest guest = addGuest("Grandma");
        Guest other = addGuest("Grandpa");
        Session session = open(guest.token());
        Session others = open(other.token());

        call(delete("/api/v1/admin/users/" + guest.id() + "/link"), admin).andExpect(status().isNoContent());

        openFails(guest.token());
        refresh(session.cookie(), 401);
        refresh(others.cookie(), 200);
        open(other.token());
        call(get("/api/v1/admin/users/" + guest.id()), admin)
                .andExpect(jsonPath("$.linkExpiresAt").value((Object) null));
        call(delete("/api/v1/admin/users/" + guest.id() + "/link"), admin).andExpect(status().isNoContent());
    }

    @Test
    void newLink_replacesTheOldOneAndItsSessions() throws Exception {
        Guest guest = addGuest("Grandma");
        Session session = open(guest.token());

        String token = JsonPath.read(body(call(post("/api/v1/admin/users/" + guest.id() + "/link"), admin)
                .andExpect(status().isCreated()).andExpect(jsonPath("$.userId").value(guest.id()))), "$.token");

        openFails(guest.token());
        refresh(session.cookie(), 401);
        refresh(open(token).cookie(), 200);
    }

    @Test
    void expiredLink_andDisabledUser_areRefused() throws Exception {
        Guest guest = addGuest("Grandma");
        User user = userRepository.findById(guest.id()).orElseThrow();
        user.setLinkExpiresAt(Instant.now().minusSeconds(1));
        userRepository.save(user);
        openFails(guest.token());

        Guest disabled = addGuest("Grandpa");
        Session session = open(disabled.token());
        call(put("/api/v1/admin/users/" + disabled.id()), admin,
                "{\"displayName\":\"Grandpa\",\"role\":\"ALBUM_VIEWER\",\"enabled\":false}").andExpect(status().isOk());
        openFails(disabled.token());
        refresh(session.cookie(), 401);

        openFails("0".repeat(48));
        mockMvc.perform(post("/api/v1/auth/link").contentType(MediaType.APPLICATION_JSON).content("{\"token\":\" \"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void biggerRole_endsTheLinkAndItsSessions_butNotOtherLogins() throws Exception {
        User vera = saveUser("vera@example.com", UserRole.ALBUM_VIEWER);
        Cookie byPassword = passwordLogin("vera@example.com").andReturn().getResponse()
                .getCookie(AuthController.REFRESH_COOKIE);
        String token = JsonPath.read(body(call(post("/api/v1/admin/users/" + vera.getId() + "/link"), admin)
                .andExpect(status().isCreated())), "$.token");
        Session session = open(token);

        call(put("/api/v1/admin/users/" + vera.getId()), admin,
                "{\"displayName\":\"Vera\",\"role\":\"USER\",\"enabled\":true}").andExpect(status().isOk())
                .andExpect(jsonPath("$.linkExpiresAt").value((Object) null));

        openFails(token);
        refresh(session.cookie(), 401);
        refresh(byPassword, 200);
        call(post("/api/v1/admin/users/" + vera.getId() + "/link"), admin).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("albums-only")));
    }

    @Test
    void guestWithoutEmail_canBeRenamedAndDeleted_butGetsNoPasswordOrOtherRole() throws Exception {
        Guest guest = addGuest("Grandma");
        String path = "/api/v1/admin/users/" + guest.id();
        call(put(path), admin, "{\"displayName\":\"Nana\",\"role\":\"ALBUM_VIEWER\",\"enabled\":true}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.displayName").value("Nana"));
        open(guest.token());
        call(put(path), admin, "{\"displayName\":\"Nana\",\"role\":\"USER\",\"enabled\":true}")
                .andExpect(status().isBadRequest());
        call(put(path), admin, "{\"displayName\":\"Nana\",\"role\":\"ALBUM_VIEWER\",\"enabled\":true,"
                + "\"password\":\"a-long-password\"}").andExpect(status().isBadRequest());
        call(delete(path), admin).andExpect(status().isNoContent());
        openFails(guest.token());
        call(get("/api/v1/albums/" + album), member).andExpect(jsonPath("$.sharing.users", hasSize(0)));
    }

    @Test
    void onlyAdmins_makeAndCancelLinks() throws Exception {
        Guest guest = addGuest("Grandma");
        String guests = "/api/v1/admin/albums/" + album + "/guests";
        String link = "/api/v1/admin/users/" + guest.id() + "/link";
        for (String caller : new String[] {member, open(guest.token()).access()}) {
            call(post(guests), caller, "{\"displayName\":\"X\"}").andExpect(status().isForbidden());
            call(post(link), caller).andExpect(status().isForbidden());
            call(delete(link), caller).andExpect(status().isForbidden());
        }
        call(post(guests), admin, "{\"displayName\":\" \"}").andExpect(status().isBadRequest());
        long users = userRepository.count();
        call(post("/api/v1/admin/albums/" + UUID.randomUUID() + "/guests"), admin, "{\"displayName\":\"X\"}")
                .andExpect(status().isNotFound());
        assertThat(userRepository.count()).isEqualTo(users);
    }

    private record Guest(long id, String token, Instant expiresAt) { }

    private record Session(String access, Cookie cookie) { }

    private Guest addGuest(String name) throws Exception {
        String json = body(call(post("/api/v1/admin/albums/" + album + "/guests"), admin,
                "{\"displayName\":\"" + name + "\"}").andExpect(status().isCreated()));
        long id = ((Number) JsonPath.read(json, "$.link.userId")).longValue();
        assertThat(JsonPath.<java.util.List<Integer>>read(json, "$.album.sharing.users[*].id")).contains((int) id);
        assertThat(userRepository.findById(id).orElseThrow().getLinkTokenHash())
                .isNotEqualTo(JsonPath.read(json, "$.link.token"));
        return new Guest(id, JsonPath.read(json, "$.link.token"),
                Instant.parse(JsonPath.read(json, "$.link.expiresAt")));
    }

    private ResultActions openLink(String token) throws Exception {
        return mockMvc.perform(post("/api/v1/auth/link").contentType(MediaType.APPLICATION_JSON)
                .content("{\"token\":\"" + token + "\"}"));
    }

    private Session open(String token) throws Exception {
        ResultActions result = openLink(token).andExpect(status().isOk());
        return new Session(JsonPath.read(body(result), "$.accessToken"),
                result.andReturn().getResponse().getCookie(AuthController.REFRESH_COOKIE));
    }

    private void openFails(String token) throws Exception {
        openLink(token).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("This link doesn't work any more. Ask for a new one."));
    }

    private Cookie refresh(Cookie cookie, int status) throws Exception {
        return mockMvc.perform(post("/api/v1/auth/refresh").cookie(cookie)).andExpect(status().is(status))
                .andReturn().getResponse().getCookie(AuthController.REFRESH_COOKIE);
    }

    private String createAlbum(String token) throws Exception {
        return JsonPath.read(body(call(post("/api/v1/albums"), token, "{\"title\":\"Summer\",\"theme\":\"classic\","
                + "\"pages\":[{\"id\":\"p1\",\"background\":{\"color\":\"#0b3d2e\"},\"elements\":[]}]}")
                .andExpect(status().isCreated())), "$.id");
    }

    private ResultActions call(MockHttpServletRequestBuilder request, String token) throws Exception {
        return mockMvc.perform(request.header("Authorization", "Bearer " + token));
    }

    private ResultActions call(MockHttpServletRequestBuilder request, String token, String json) throws Exception {
        return call(request.contentType(MediaType.APPLICATION_JSON).content(json), token);
    }

    private static String body(ResultActions result) throws Exception {
        return result.andReturn().getResponse().getContentAsString();
    }

    private User saveUser(String email, UserRole role) {
        return userRepository.save(User.builder().email(email).displayName(email)
                .passwordHash(passwordEncoder.encode(PASSWORD)).role(role).enabled(true).build());
    }

    private ResultActions passwordLogin(String email) throws Exception {
        return mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}"));
    }

    private String login(String email) throws Exception {
        return JsonPath.read(body(passwordLogin(email).andExpect(status().isOk())), "$.accessToken");
    }
}
