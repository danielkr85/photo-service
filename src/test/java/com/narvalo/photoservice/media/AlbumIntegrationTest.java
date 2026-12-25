package com.narvalo.photoservice.media;

import com.jayway.jsonpath.JsonPath;
import com.narvalo.photoservice.IntegrationTest;
import com.narvalo.photoservice.entity.DerivativeKind;
import com.narvalo.photoservice.entity.Media;
import com.narvalo.photoservice.entity.MediaDerivative;
import com.narvalo.photoservice.entity.MediaStatus;
import com.narvalo.photoservice.entity.TakenAtSource;
import com.narvalo.photoservice.entity.User;
import com.narvalo.photoservice.entity.UserGroup;
import com.narvalo.photoservice.entity.UserRole;
import com.narvalo.photoservice.processing.ProcessingWorker;
import com.narvalo.photoservice.processing.TestVideos;
import com.narvalo.photoservice.processing.VideoInfo;
import com.narvalo.photoservice.processing.VideoTools;
import com.narvalo.photoservice.repository.AlbumRepository;
import com.narvalo.photoservice.repository.GroupRepository;
import com.narvalo.photoservice.repository.MediaDerivativeRepository;
import com.narvalo.photoservice.repository.MediaRepository;
import com.narvalo.photoservice.repository.UserRepository;
import com.narvalo.photoservice.security.TestDatabase;
import com.narvalo.photoservice.storage.ObjectStorage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Albums: who sees them and what of their items, who changes and shares them, music, and albums-only accounts. */
@IntegrationTest
class AlbumIntegrationTest {

    private static final String PASSWORD = "integration-password";
    private static final HttpClient HTTP = HttpClient.newHttpClient();

    @Autowired private WebApplicationContext context;
    @Autowired private UserRepository userRepository;
    @Autowired private GroupRepository groupRepository;
    @Autowired private MediaRepository mediaRepository;
    @Autowired private MediaDerivativeRepository derivativeRepository;
    @Autowired private AlbumRepository albumRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private ProcessingWorker worker;
    @Autowired private ObjectStorage storage;
    @Autowired private VideoTools videoTools;

    @TempDir Path dir;

    private MockMvc mockMvc;
    private User carol;
    private User bob;
    private User vera;
    private Long familyId;
    private String admin;
    private String creator;
    private String user;
    private String viewer;

    @BeforeEach
    void setUp() throws Exception {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        TestDatabase.clear(context);
        saveUser("admin@example.com", "Admin", UserRole.ADMIN);
        carol = saveUser("carol@example.com", "Carol", UserRole.USER);
        bob = saveUser("bob@example.com", "Bob", UserRole.USER);
        vera = saveUser("vera@example.com", "Vera", UserRole.ALBUM_VIEWER);
        UserGroup family = UserGroup.builder().name("Family").build();
        family.getMembers().add(vera);
        familyId = groupRepository.save(family).getId();
        admin = login("admin@example.com");
        creator = login("carol@example.com");
        user = login("bob@example.com");
        viewer = login("vera@example.com");
    }

    @Test
    void albumsOnlyAccounts_reachAlbumsAndTheirProfile_butNothingElse() throws Exception {
        call(get("/api/v1/albums"), viewer).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));
        call(get("/api/v1/users/me"), viewer).andExpect(jsonPath("$.role").value("ALBUM_VIEWER"));
        for (String path : List.of("/media", "/media/days", "/media/timeline", "/media/facets", "/media/ids",
                "/media/" + UUID.randomUUID(), "/tags", "/admin/users", "/albums/sharing-options")) {
            call(get("/api/v1" + path), viewer).andExpect(status().isForbidden());
        }
        call(post("/api/v1/uploads"), viewer, "{}").andExpect(status().isForbidden());
        call(post("/api/v1/tags"), viewer, "{\"name\":\"x\"}").andExpect(status().isForbidden());
        call(post("/api/v1/albums"), viewer, createBody()).andExpect(status().isForbidden());
        call(put("/api/v1/users/me/pin"), viewer, "{\"pin\":\"2468\"}").andExpect(status().isForbidden());
        call(post("/api/v1/users/me/unlock"), viewer, "{\"pin\":\"2468\"}").andExpect(status().isForbidden());
    }

    @Test
    void usersAndAdmins_createAlbums() throws Exception {
        call(get("/api/v1/albums/sharing-options"), user).andExpect(status().isOk())
                .andExpect(jsonPath("$.users[*].name", contains("Admin", "Carol", "Vera")));
        call(post("/api/v1/albums"), admin, createBody()).andExpect(status().isCreated());
        call(post("/api/v1/albums"), creator, createBody())
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.mine").value(true))
                .andExpect(jsonPath("$.canEdit").value(true))
                .andExpect(jsonPath("$.version").value(1))
                .andExpect(jsonPath("$.pages[0].transition").value("slide"))
                .andExpect(jsonPath("$.sharing.groups", hasSize(0)));
    }

    @Test
    void sharing_showsTheAlbumAndItsItems_butOnlyInsideTheAlbum() throws Exception {
        Media photo = saveReady(carol);
        String id = createAlbum(creator, photo.getId());
        call(get("/api/v1/albums/" + id), viewer).andExpect(status().isNotFound());
        call(get("/api/v1/albums/" + id), user).andExpect(status().isNotFound());

        share(creator, id, List.of(familyId), List.of(bob.getId())).andExpect(status().isOk())
                .andExpect(jsonPath("$.sharing.groups[0].name").value("Family"))
                .andExpect(jsonPath("$.sharing.users[0].name").value("Bob"));

        for (String token : List.of(viewer, user)) { // through the group, and directly
            call(get("/api/v1/albums"), token).andExpect(jsonPath("$", hasSize(1)))
                    .andExpect(jsonPath("$[0].coverUrl").isString())
                    .andExpect(jsonPath("$[0].canEdit").value(false));
            String body = call(get("/api/v1/albums/" + id), token).andExpect(status().isOk())
                    .andExpect(jsonPath("$.items", hasSize(1)))
                    .andExpect(jsonPath("$.items[0].thumbUrl").isString())
                    .andExpect(jsonPath("$.items[0].previewUrl").isString())
                    .andExpect(jsonPath("$.sharing").value(nullValue()))
                    .andReturn().getResponse().getContentAsString();
            assertThat(body).doesNotContain(photo.getOriginalKey()).doesNotContain(photo.getOriginalFilename());
        }
        // The library doesn't change for them.
        call(get("/api/v1/media/" + photo.getId()), user).andExpect(status().isNotFound());
        call(get("/api/v1/media"), user).andExpect(jsonPath("$.items", hasSize(0)));

        // Looking is all they can do.
        call(put("/api/v1/albums/" + id), user, updateBody(1, photo.getId())).andExpect(status().isForbidden());
        share(user, id, List.of(), List.of()).andExpect(status().isForbidden());
        call(delete("/api/v1/albums/" + id), viewer).andExpect(status().isForbidden());

        share(creator, id, List.of(), List.of()).andExpect(status().isOk());
        call(get("/api/v1/albums/" + id), viewer).andExpect(status().isNotFound());
    }

    @Test
    void otherPeoplesItems_areNotPassedOn() throws Exception {
        Media hers = saveReady(carol);
        Media bobs = saveReady(bob);
        // A creator can't even place what they can't see.
        call(post("/api/v1/albums"), creator, createBody(bobs.getId())).andExpect(status().isNotFound());

        // An admin can place it in Carol's album, but only people who see Bob's photo anyway find it there.
        String id = createAlbum(creator, hers.getId());
        share(creator, id, List.of(familyId), List.of(bob.getId())).andExpect(status().isOk());
        call(put("/api/v1/albums/" + id), admin, updateBody(1, hers.getId(), bobs.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(2)))
                .andExpect(jsonPath("$.items[?(@.opened == false)].id", contains(bobs.getId().toString())));
        String body = call(get("/api/v1/albums/" + id), viewer)
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.pages[0].elements", hasSize(1)))
                .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain(bobs.getId().toString());
        call(get("/api/v1/albums/" + id), user).andExpect(jsonPath("$.items", hasSize(2)));

        // Carol sees that something is there, not what, and can still save her album.
        call(get("/api/v1/albums/" + id), creator)
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.pages[0].elements", hasSize(2)));
        call(put("/api/v1/albums/" + id), creator, updateBody(2, hers.getId(), bobs.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(1)));
    }

    @Test
    void otherPeoplesItems_areShownToEveryoneOnceAnAdminSaysSo_inThatAlbumOnly() throws Exception {
        Media hers = saveReady(carol);
        Media bobs = saveReady(bob);
        String id = createAlbum(creator, hers.getId());
        String second = createAlbum(creator, hers.getId());
        for (String album : List.of(id, second)) {
            call(put("/api/v1/albums/" + album), admin, updateBody(1, hers.getId(), bobs.getId()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items[1].ownerName").value("Bob"))
                    .andExpect(jsonPath("$.items[0].ownerName").value(nullValue()));
            share(creator, album, List.of(familyId), List.of()).andExpect(status().isOk());
        }

        // Carol owns the album, but Bob's photo isn't hers to pass on.
        for (String caller : List.of(creator, user, viewer)) {
            open(caller, id, true, bobs.getId()).andExpect(status().isForbidden());
        }
        open(admin, id, true, bobs.getId(), saveReady(bob).getId()).andExpect(status().isNotFound());
        call(get("/api/v1/albums/" + id), viewer).andExpect(jsonPath("$.items", hasSize(1)));

        open(admin, id, true, bobs.getId()).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[?(@.opened == true)]", hasSize(2)))
                .andExpect(jsonPath("$.items[1].ownerName").value("Bob"));
        String body = call(get("/api/v1/albums/" + id), viewer)
                .andExpect(jsonPath("$.items", hasSize(2)))
                .andExpect(jsonPath("$.items[1].previewUrl").isString())
                .andExpect(jsonPath("$.items[1].ownerName").value(nullValue()))
                .andExpect(jsonPath("$.pages[0].elements", hasSize(2)))
                .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain(bobs.getOriginalKey()).doesNotContain(bobs.getOriginalFilename());
        call(get("/api/v1/albums/" + second), viewer).andExpect(jsonPath("$.items", hasSize(1)));
        call(get("/api/v1/media/" + bobs.getId()), creator).andExpect(status().isNotFound());

        // Never for accounts without a PIN once it is sensitive.
        bobs = mediaRepository.findById(bobs.getId()).orElseThrow();
        bobs.setSensitive(true);
        mediaRepository.save(bobs);
        call(get("/api/v1/albums/" + id), viewer).andExpect(jsonPath("$.items", hasSize(1)));
        bobs.setSensitive(false);
        mediaRepository.save(bobs);
        call(get("/api/v1/albums/" + id), viewer).andExpect(jsonPath("$.items", hasSize(2)));

        open(admin, id, false, bobs.getId()).andExpect(status().isOk());
        call(get("/api/v1/albums/" + id), viewer).andExpect(jsonPath("$.items", hasSize(1)));

        // Saving keeps it open; taking it off the pages forgets it.
        open(admin, id, true, bobs.getId()).andExpect(status().isOk());
        call(put("/api/v1/albums/" + id), creator, updateBody(2, hers.getId(), bobs.getId())).andExpect(status().isOk());
        call(get("/api/v1/albums/" + id), viewer).andExpect(jsonPath("$.items", hasSize(2)));
        call(put("/api/v1/albums/" + id), admin, updateBody(3, hers.getId())).andExpect(status().isOk());
        call(put("/api/v1/albums/" + id), admin, updateBody(4, hers.getId(), bobs.getId())).andExpect(status().isOk());
        call(get("/api/v1/albums/" + id), viewer).andExpect(jsonPath("$.items", hasSize(1)));

        // Removing the photo for good, or the album, isn't held up by it.
        open(admin, id, true, bobs.getId()).andExpect(status().isOk());
        mediaRepository.deleteById(bobs.getId());
        call(get("/api/v1/albums/" + id), admin).andExpect(jsonPath("$.items", hasSize(1)));
        call(delete("/api/v1/albums/" + id), creator).andExpect(status().isNoContent());
    }

    @Test
    void trashedAndPurgedItems_disappearFromTheAlbum() throws Exception {
        Media photo = saveReady(carol);
        Media other = saveReady(carol);
        String id = createAlbum(creator, photo.getId(), other.getId());
        share(creator, id, List.of(familyId), List.of()).andExpect(status().isOk());

        call(delete("/api/v1/media/" + photo.getId()), creator).andExpect(status().isNoContent());
        call(get("/api/v1/albums/" + id), viewer).andExpect(jsonPath("$.items", hasSize(1)));
        call(post("/api/v1/media/" + photo.getId() + "/restore"), creator).andExpect(status().isOk());
        call(get("/api/v1/albums/" + id), viewer).andExpect(jsonPath("$.items", hasSize(2)));

        derivativeRepository.deleteAll(derivativeRepository.findByMediaId(photo.getId()));
        mediaRepository.deleteById(photo.getId()); // what the purge does; the album must not stand in its way
        call(put("/api/v1/albums/" + id), creator, updateBody(1, photo.getId(), other.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pages[0].elements", hasSize(1)))
                .andExpect(jsonPath("$.pages[0].elements[0].mediaId").value(other.getId().toString()));
    }

    @Test
    void sensitiveItems_stayLockedInAlbums_andAreLeftOutForPeopleWithoutAPin() throws Exception {
        Media photo = saveReady(carol);
        photo.setSensitive(true);
        mediaRepository.save(photo);
        String id = createAlbum(creator, photo.getId());
        share(creator, id, List.of(familyId), List.of(bob.getId())).andExpect(status().isOk());

        for (String token : List.of(user, creator)) {
            call(get("/api/v1/albums"), token).andExpect(jsonPath("$[0].coverUrl").value(nullValue()));
            call(get("/api/v1/albums/" + id), token)
                    .andExpect(jsonPath("$.items[0].locked").value(true))
                    .andExpect(jsonPath("$.items[0].thumbUrl").value(nullValue()))
                    .andExpect(jsonPath("$.items[0].previewUrl").value(nullValue()));
        }
        call(put("/api/v1/users/me/pin"), user, "{\"pin\":\"2468\"}").andExpect(status().isNoContent());
        String unlock = JsonPath.read(call(post("/api/v1/users/me/unlock"), user, "{\"pin\":\"2468\"}")
                .andReturn().getResponse().getContentAsString(), "$.unlockToken");
        call(get("/api/v1/albums/" + id).header("X-Unlock-Token", unlock), user)
                .andExpect(jsonPath("$.items[0].locked").value(false))
                .andExpect(jsonPath("$.items[0].previewUrl").isString());

        // Albums-only accounts have no PIN: not even a hint that something is missing.
        call(get("/api/v1/albums"), viewer).andExpect(jsonPath("$[0].coverUrl").value(nullValue()));
        String body = call(get("/api/v1/albums/" + id), viewer)
                .andExpect(jsonPath("$.items", hasSize(0)))
                .andExpect(jsonPath("$.pages[0].elements", hasSize(0)))
                .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain(photo.getId().toString());

        // A token from before somebody became one is worth nothing.
        call(put("/api/v1/admin/users/" + bob.getId()), admin,
                "{\"displayName\":\"Bob\",\"role\":\"ALBUM_VIEWER\",\"enabled\":true}").andExpect(status().isOk());
        call(get("/api/v1/albums/" + id).header("X-Unlock-Token", unlock), login("bob@example.com"))
                .andExpect(jsonPath("$.items", hasSize(0)));
    }

    @Test
    void saving_refusesOutdatedVersionsAndHarmfulValues() throws Exception {
        String id = createAlbum(creator);
        call(put("/api/v1/albums/" + id), creator, updateBody(1)).andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(2));
        call(put("/api/v1/albums/" + id), creator, updateBody(1)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(containsString("Reload")));

        for (String[] change : new String[][] {
                {"#0b3d2e", "red;background:url(//evil)"}, {"\"slide\"", "\"Sl ide\""}, {"\"christmas\"", "\"../x\""},
                {"\"pages\":[", "\"pages\":[null,"}, {"\"NONE\"", "\"TUNE\""}}) {
            call(put("/api/v1/albums/" + id), creator, updateBody(2).replace(change[0], change[1]))
                    .andExpect(status().isBadRequest());
        }
        call(put("/api/v1/albums/" + id), creator, updateBody(2).replace("\"elements\":[]", "\"elements\":[{"
                + "\"id\":\"s\",\"kind\":\"STICKER\",\"x\":1,\"y\":1,\"width\":50,\"height\":50,\"rotation\":0}]"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("incomplete")));
        call(put("/api/v1/albums/" + id), creator, updateBody(2)
                .replace("{\"kind\":\"NONE\"}", "{\"kind\":\"TUNE\",\"tune\":\"jingle-bells\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.music.tune").value("jingle-bells"));
    }

    @Test
    void saving_keepsTheSiteThemeAndHowPhotosAreCropped() throws Exception {
        String id = createAlbum(creator);
        UUID photo = saveReady(carol).getId();
        call(get("/api/v1/albums/" + id), creator)
                .andExpect(jsonPath("$.siteTheme.palette").value(nullValue()))
                .andExpect(jsonPath("$.siteTheme.brightness").value(nullValue()));

        String body = updateBody(1, photo)
                .replace("\"siteTheme\":{}", "\"siteTheme\":{\"palette\":\"meadow\",\"brightness\":\"dark\"}")
                .replace("\"caption\"", "\"crop\":{\"x\":0.25,\"y\":1,\"zoom\":2.5},\"caption\"");
        for (String[] change : new String[][] {
                {"\"dark\"", "\"auto\""}, {"\"meadow\"", "\"Mea dow\""}, {"\"x\":0.25", "\"x\":1.1"},
                {"\"zoom\":2.5", "\"zoom\":0.5"}, {"\"zoom\":2.5", "\"zoom\":null"}}) {
            call(put("/api/v1/albums/" + id), creator, body.replace(change[0], change[1]))
                    .andExpect(status().isBadRequest());
        }
        call(put("/api/v1/albums/" + id), creator, body).andExpect(status().isOk());
        call(get("/api/v1/albums/" + id), creator)
                .andExpect(jsonPath("$.siteTheme.palette").value("meadow"))
                .andExpect(jsonPath("$.siteTheme.brightness").value("dark"))
                .andExpect(jsonPath("$.pages[0].elements[0].crop.x").value(0.25))
                .andExpect(jsonPath("$.pages[0].elements[0].crop.zoom").value(2.5));
    }

    @Test
    void saving_keepsBackgroundAnimationsAndPartsOfVideos() throws Exception {
        String id = createAlbum(creator);
        UUID video = saveReady(carol).getId();
        call(get("/api/v1/albums/" + id), creator)
                .andExpect(jsonPath("$.pages[0].background.animation").value(nullValue()));
        String body = updateBody(1, video)
                .replaceAll("(\"background\":\\{[^}]*)}", "$1,\"animation\":\"snow\"}")
                .replace("\"caption\"", "\"trim\":{\"startMs\":1500,\"endMs\":4000},\"caption\"");
        for (String[] change : new String[][] {
                {"\"animation\":\"snow\"", "\"animation\":\"Sn ow\""}, {"\"startMs\":1500", "\"startMs\":-1"},
                {"\"startMs\":1500", "\"startMs\":null"}, {"\"endMs\":4000", "\"endMs\":1900"}}) {
            assertThat(body).contains(change[0]);
            call(put("/api/v1/albums/" + id), creator, body.replace(change[0], change[1]))
                    .andExpect(status().isBadRequest());
        }
        call(put("/api/v1/albums/" + id), creator, body).andExpect(status().isOk());
        call(get("/api/v1/albums/" + id), creator)
                .andExpect(jsonPath("$.pages[0].background.animation").value("snow"))
                .andExpect(jsonPath("$.pages[0].elements[0].trim.startMs").value(1500))
                .andExpect(jsonPath("$.pages[0].elements[0].trim.endMs").value(4000));
    }

    @Test
    void theme_isRememberedPerUser_albumsOnlyAccountsIncluded() throws Exception {
        call(get("/api/v1/users/me"), viewer).andExpect(jsonPath("$.theme").value(nullValue()));
        call(put("/api/v1/users/me/theme"), viewer, "{\"palette\":\"ocean\",\"brightness\":\"auto\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.theme.palette").value("ocean"));
        call(get("/api/v1/users/me"), viewer).andExpect(jsonPath("$.theme.brightness").value("auto"));
        call(get("/api/v1/users/me"), user).andExpect(jsonPath("$.theme").value(nullValue()));
        for (String bad : List.of("{\"palette\":\"ocean\"}", "{\"palette\":\"O cean\",\"brightness\":\"dark\"}",
                "{\"palette\":\"ocean\",\"brightness\":\"dim\"}")) {
            call(put("/api/v1/users/me/theme"), viewer, bad).andExpect(status().isBadRequest());
        }
    }

    @Test
    void rolesDecide_whoMayKeepEditing_andOwnersOfAlbumsCantBeDeleted() throws Exception {
        String id = createAlbum(creator);
        call(delete("/api/v1/admin/users/" + carol.getId()), admin).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(containsString("albums")));

        call(put("/api/v1/admin/users/" + carol.getId()), admin,
                "{\"displayName\":\"Carol\",\"role\":\"ALBUM_VIEWER\",\"enabled\":true}").andExpect(status().isOk());
        String demoted = login("carol@example.com");
        call(get("/api/v1/albums/" + id), demoted).andExpect(status().isOk())
                .andExpect(jsonPath("$.canEdit").value(false));
        call(put("/api/v1/albums/" + id), demoted, updateBody(1)).andExpect(status().isForbidden());

        // An admin manages everybody's albums; deleting someone it is shared with just drops the share.
        share(admin, id, List.of(), List.of(vera.getId())).andExpect(status().isOk());
        call(delete("/api/v1/admin/users/" + vera.getId()), admin).andExpect(status().isNoContent());
        call(delete("/api/v1/admin/groups/" + familyId), admin).andExpect(status().isNoContent());
        call(delete("/api/v1/albums/" + id), admin).andExpect(status().isNoContent());
        assertThat(albumRepository.count()).isZero();
    }

    @Test
    void songs_areUploadedPlayedAndRemovedWithTheAlbum() throws Exception {
        String id = createAlbum(creator);
        share(creator, id, List.of(familyId), List.of()).andExpect(status().isOk());
        call(post("/api/v1/albums/" + id + "/songs"), creator, "{\"filename\":\"a.exe\",\"size\":5}")
                .andExpect(status().isBadRequest());
        call(post("/api/v1/albums/" + id + "/songs"), viewer, "{\"filename\":\"a.mp3\",\"size\":5}")
                .andExpect(status().isForbidden());

        byte[] song = "ID3 not really music".getBytes();
        String start = call(post("/api/v1/albums/" + id + "/songs"), creator,
                "{\"filename\":\"Our song.MP3\",\"size\":" + song.length + "}")
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        call(get("/api/v1/albums/" + id), viewer).andExpect(jsonPath("$.songs", hasSize(0))); // not there yet
        HttpResponse<Void> sent = HTTP.send(HttpRequest.newBuilder(
                        URI.create(JsonPath.read(start, "$.parts[0].url")))
                .PUT(HttpRequest.BodyPublishers.ofByteArray(song)).build(), HttpResponse.BodyHandlers.discarding());
        String etag = sent.headers().firstValue("ETag").orElseThrow().replace("\"", "\\\"");
        String songId = JsonPath.read(start, "$.songId");
        call(post("/api/v1/albums/" + id + "/songs/" + songId + "/complete"), creator,
                "{\"parts\":[{\"partNumber\":1,\"etag\":\"" + etag + "\"}]}").andExpect(status().isOk());

        String url = JsonPath.read(call(get("/api/v1/albums/" + id), viewer)
                .andExpect(jsonPath("$.songs[0].filename").value("Our song.MP3"))
                .andReturn().getResponse().getContentAsString(), "$.songs[0].url");
        HttpResponse<byte[]> played = HTTP.send(HttpRequest.newBuilder(URI.create(url)).build(),
                HttpResponse.BodyHandlers.ofByteArray());
        assertThat(played.body()).isEqualTo(song);
        assertThat(played.headers().firstValue("Content-Type")).contains("audio/mpeg");

        call(delete("/api/v1/albums/" + id), creator).andExpect(status().isNoContent());
        assertThat(storage.size("albums/" + id + "/" + songId + ".mp3")).isEqualTo(-1);
    }

    @Test
    void videos_reachAlbumViewersOnlyAsACopyWithoutTheirLocation() throws Exception {
        assumeTrue(TestVideos.ffmpegAvailable(), "ffmpeg is not installed");
        Path file = TestVideos.make(dir.resolve("clip.mp4"), TestVideos.h264(), "location=+40.6892-074.0445/");
        assertThat(videoTools.probe(file).latitude()).isNotNull();
        Media video = saveReady(carol);
        video.setType(com.narvalo.photoservice.entity.MediaType.VIDEO);
        video.setOriginalFilename("clip.mp4");
        video.setSizeBytes(Files.size(file));
        mediaRepository.save(video);
        storage.upload(video.getOriginalKey(), file, "video/mp4");

        String id = createAlbum(creator, video.getId());
        share(creator, id, List.of(familyId), List.of()).andExpect(status().isOk());
        call(get("/api/v1/albums/" + id), viewer)
                .andExpect(jsonPath("$.items[0].playbackUrl").value(nullValue())); // not the original meanwhile
        call(get("/api/v1/albums/" + id), creator).andExpect(jsonPath("$.items[0].playbackUrl").isString());

        worker.drain();

        assertThat(mediaRepository.findById(video.getId()).orElseThrow().getStatus()).isEqualTo(MediaStatus.READY);
        String url = JsonPath.read(call(get("/api/v1/albums/" + id), viewer)
                .andReturn().getResponse().getContentAsString(), "$.items[0].playbackUrl");
        Path copy = dir.resolve("copy.mp4");
        HTTP.send(HttpRequest.newBuilder(URI.create(url)).build(), HttpResponse.BodyHandlers.ofFile(copy));
        VideoInfo info = videoTools.probe(copy);
        assertThat(info.latitude()).isNull();
        assertThat(info.browserSafe("mp4")).isTrue();
        assertThat(info.durationMs()).isBetween(1900L, 2200L);
    }

    private String createAlbum(String token, UUID... media) throws Exception {
        return JsonPath.read(call(post("/api/v1/albums"), token, createBody(media)).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.id");
    }

    private ResultActions share(String token, String id, List<Long> groups, List<Long> users) throws Exception {
        return call(put("/api/v1/albums/" + id + "/sharing"), token,
                "{\"groupIds\":" + groups + ",\"userIds\":" + users + "}");
    }

    private ResultActions open(String token, String id, boolean opened, UUID... media) throws Exception {
        String ids = Arrays.stream(media).map(m -> "\"" + m + "\"").collect(Collectors.joining(","));
        return call(put("/api/v1/admin/albums/" + id + "/opened-items"), token,
                "{\"mediaIds\":[" + ids + "],\"opened\":" + opened + "}");
    }

    private static String createBody(UUID... media) {
        return "{\"title\":\"Christmas 2026\",\"theme\":\"christmas\",\"pages\":" + pages(media) + "}";
    }

    private static String updateBody(int version, UUID... media) {
        return "{\"version\":" + version + ",\"title\":\"Christmas 2026\",\"description\":null,"
                + "\"theme\":\"christmas\",\"siteTheme\":{},\"pages\":" + pages(media) + ",\"music\":{\"kind\":\"NONE\"}}";
    }

    private static String pages(UUID... media) {
        String elements = Arrays.stream(media).map(m -> "{\"id\":\"e-" + m.toString().substring(0, 8)
                + "\",\"kind\":\"MEDIA\",\"x\":10,\"y\":20.5,\"width\":400,\"height\":300,\"rotation\":-4,"
                + "\"mediaId\":\"" + m + "\",\"frame\":{\"style\":\"lights\",\"color\":\"#aa0000\",\"width\":20},"
                + "\"caption\":\"Hi\"}").collect(Collectors.joining(","));
        return "[{\"id\":\"p1\",\"background\":{\"color\":\"#0b3d2e\",\"pattern\":\"snow\"},\"transition\":\"slide\",\"elements\":["
                + elements + "]}]";
    }

    /** A processed photo with its two pictures registered (the files themselves aren't needed). */
    private Media saveReady(User owner) {
        UUID id = UUID.randomUUID();
        Instant at = Instant.parse("2025-12-24T18:00:00Z");
        Media media = mediaRepository.save(Media.builder()
                .id(id).owner(owner).type(com.narvalo.photoservice.entity.MediaType.PHOTO)
                .status(MediaStatus.READY).sha256((id.toString() + id).replace("-", "")).sizeBytes(1)
                .mimeType("image/jpeg").originalFilename("IMG-" + id + ".jpg")
                .originalKey("originals/test/" + id + ".jpg")
                .takenAt(at).takenAtSource(TakenAtSource.EXIF).createdAt(at).updatedAt(at).build());
        for (DerivativeKind kind : List.of(DerivativeKind.THUMB, DerivativeKind.PREVIEW)) {
            derivativeRepository.save(MediaDerivative.builder().mediaId(id).kind(kind)
                    .s3Key("derivatives/" + id + "/" + kind.name().toLowerCase() + ".jpg").mimeType("image/jpeg")
                    .width(512).height(384).sizeBytes(1).build());
        }
        return media;
    }

    private ResultActions call(MockHttpServletRequestBuilder request, String token) throws Exception {
        return mockMvc.perform(request.header("Authorization", "Bearer " + token));
    }

    private ResultActions call(MockHttpServletRequestBuilder request, String token, String json) throws Exception {
        return call(request.contentType(MediaType.APPLICATION_JSON).content(json), token);
    }

    private User saveUser(String email, String name, UserRole role) {
        return userRepository.save(User.builder().email(email).displayName(name)
                .passwordHash(passwordEncoder.encode(PASSWORD)).role(role).enabled(true).build());
    }

    private String login(String email) throws Exception {
        return JsonPath.read(mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.accessToken");
    }
}
