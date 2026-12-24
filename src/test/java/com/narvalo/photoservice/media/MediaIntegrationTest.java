package com.narvalo.photoservice.media;

import com.jayway.jsonpath.JsonPath;
import com.narvalo.photoservice.IntegrationTest;
import com.narvalo.photoservice.entity.Media;
import com.narvalo.photoservice.entity.MediaStatus;
import com.narvalo.photoservice.entity.TakenAtSource;
import com.narvalo.photoservice.entity.User;
import com.narvalo.photoservice.entity.UserGroup;
import com.narvalo.photoservice.entity.UserRole;
import com.narvalo.photoservice.processing.ProcessingWorker;
import com.narvalo.photoservice.repository.GroupRepository;
import com.narvalo.photoservice.repository.MediaRepository;
import com.narvalo.photoservice.repository.UserRepository;
import com.narvalo.photoservice.security.TestDatabase;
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

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The media library end to end against PostgreSQL and MinIO: browser-style multipart uploads through presigned
 * URLs, processing, tag-based access control and keyset paging.
 */
@IntegrationTest
class MediaIntegrationTest {

    private static final String PASSWORD = "integration-password";
    private static final HttpClient HTTP = HttpClient.newHttpClient();

    @Autowired private WebApplicationContext context;
    @Autowired private UserRepository userRepository;
    @Autowired private GroupRepository groupRepository;
    @Autowired private MediaRepository mediaRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private ProcessingWorker worker;

    private MockMvc mockMvc;
    private User alice;
    private User bob;
    private String aliceToken;
    private String bobToken;
    private String carolToken;
    private String adminToken;
    private Long familyId;

    @BeforeEach
    void setUp() throws Exception {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        TestDatabase.clear(context);
        saveUser("admin@example.com", "Admin", UserRole.ADMIN);
        alice = saveUser("alice@example.com", "Alice", UserRole.USER);
        bob = saveUser("bob@example.com", "Bob", UserRole.USER);
        saveUser("carol@example.com", "Carol", UserRole.USER);
        UserGroup family = UserGroup.builder().name("Family").build();
        family.getMembers().add(bob);
        familyId = groupRepository.save(family).getId();
        aliceToken = login("alice@example.com");
        bobToken = login("bob@example.com");
        carolToken = login("carol@example.com");
        adminToken = login("admin@example.com");
    }

    @Test
    void upload_isProcessedIntoThumbnailAndPreview() throws Exception {
        byte[] jpeg = jpeg(1200, 800);
        Instant fileDate = Instant.parse("2021-06-01T10:15:30Z");
        String id = upload(aliceToken, "beach.jpg", "image/jpeg", jpeg, fileDate);

        call(get("/api/v1/media/" + id), aliceToken)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PROCESSING"));
        assertThat(worker.drain()).isEqualTo(1);

        String body = call(get("/api/v1/media/" + id), aliceToken)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("READY"))
                .andExpect(jsonPath("$.width").value(1200))
                .andExpect(jsonPath("$.height").value(800))
                .andExpect(jsonPath("$.takenAt").value("2021-06-01T10:15:30Z"))
                .andExpect(jsonPath("$.takenAtSource").value("FILE_MTIME"))
                .andExpect(jsonPath("$.owner.displayName").value("Alice"))
                .andExpect(jsonPath("$.canEdit").value(true))
                .andExpect(jsonPath("$.fNumber").hasJsonPath())
                .andReturn().getResponse().getContentAsString();

        // The presigned URLs work without any Authorization header, as in an <img> tag.
        HttpResponse<byte[]> thumb = fetch(JsonPath.read(body, "$.thumbUrl"));
        assertThat(thumb.statusCode()).isEqualTo(200);
        BufferedImage thumbImage = ImageIO.read(new java.io.ByteArrayInputStream(thumb.body()));
        assertThat(Math.max(thumbImage.getWidth(), thumbImage.getHeight())).isEqualTo(512);
        HttpResponse<byte[]> original = fetch(JsonPath.read(body, "$.originalUrl"));
        assertThat(original.body()).isEqualTo(jpeg);
        assertThat(original.headers().firstValue("Content-Disposition").orElse(""))
                .contains("attachment").contains("beach.jpg");

        call(get("/api/v1/media"), aliceToken)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].id").value(id))
                .andExpect(jsonPath("$.items[0].mine").value(true))
                .andExpect(jsonPath("$.items[0].thumbUrl").isString())
                .andExpect(jsonPath("$.nextCursor").doesNotExist());
    }

    @Test
    void duplicateUpload_isRejectedAndOnlyRevealsTheIdToThoseWhoCanSeeIt() throws Exception {
        byte[] jpeg = jpeg(40, 30);
        String id = upload(aliceToken, "a.jpg", "image/jpeg", jpeg, null);

        call(post("/api/v1/uploads"), aliceToken, startBody("copy.jpg", "image/jpeg", jpeg, null))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.existingMediaId").value(id));
        call(post("/api/v1/uploads"), carolToken, startBody("copy.jpg", "image/jpeg", jpeg, null))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.existingMediaId").doesNotExist());
    }

    @Test
    void sharing_followsTagGrantsToGroups() throws Exception {
        String id = upload(aliceToken, "a.jpg", "image/jpeg", jpeg(64, 48), null);
        worker.drain();

        // Untagged: private to the owner (and admins).
        call(get("/api/v1/media/" + id), bobToken).andExpect(status().isNotFound());
        call(get("/api/v1/media"), bobToken).andExpect(jsonPath("$.items", hasSize(0)));
        call(get("/api/v1/media/" + id), adminToken)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.canEdit").value(false));

        Number tagId = JsonPath.read(call(post("/api/v1/tags"), aliceToken, "{\"name\":\" Holidays  2024 \"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Holidays 2024"))
                .andReturn().getResponse().getContentAsString(), "$.id");
        call(post("/api/v1/tags"), bobToken, "{\"name\":\"holidays 2024\"}").andExpect(status().isConflict());
        call(put("/api/v1/media/" + id + "/tags"), aliceToken, "{\"tagIds\":[" + tagId + "]}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tags[0].name").value("Holidays 2024"));

        // Tagged but the tag isn't shared yet.
        call(get("/api/v1/media/" + id), bobToken).andExpect(status().isNotFound());

        // Only admins share tags with groups.
        call(put("/api/v1/admin/tags/" + tagId + "/grants"), aliceToken, "{\"groupIds\":[" + familyId + "]}")
                .andExpect(status().isForbidden());
        call(put("/api/v1/admin/tags/" + tagId + "/grants"), adminToken, "{\"groupIds\":[" + familyId + "]}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sharedWith[0].name").value("Family"));

        call(get("/api/v1/media/" + id), bobToken)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mine").value(false))
                .andExpect(jsonPath("$.canEdit").value(false))
                .andExpect(jsonPath("$.tags[0].sharedWith[0].name").value("Family"));
        call(get("/api/v1/media"), bobToken).andExpect(jsonPath("$.items", hasSize(1)));
        call(get("/api/v1/media/" + id), carolToken).andExpect(status().isNotFound());

        // Seeing is not editing: only the owner changes tags and metadata, admins included.
        call(put("/api/v1/media/" + id + "/tags"), bobToken, "{\"tagIds\":[]}").andExpect(status().isForbidden());
        call(patch("/api/v1/media/" + id), adminToken, "{\"title\":\"x\"}").andExpect(status().isForbidden());
        call(patch("/api/v1/media/" + id), carolToken, "{\"title\":\"x\"}").andExpect(status().isNotFound());

        // Removing the tag makes it private again.
        call(put("/api/v1/media/" + id + "/tags"), aliceToken, "{\"tagIds\":[]}").andExpect(status().isOk());
        call(get("/api/v1/media/" + id), bobToken).andExpect(status().isNotFound());
    }

    @Test
    void ownerEditsMetadata() throws Exception {
        String id = upload(aliceToken, "a.jpg", "image/jpeg", jpeg(64, 48), null);
        worker.drain();

        call(patch("/api/v1/media/" + id), aliceToken,
                "{\"title\":\"  Sunset \",\"description\":\" \",\"takenAt\":\"2019-12-31T23:59:00Z\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Sunset"))
                .andExpect(jsonPath("$.description").doesNotExist())
                .andExpect(jsonPath("$.takenAt").value("2019-12-31T23:59:00Z"))
                .andExpect(jsonPath("$.takenAtSource").value("MANUAL"));
        call(patch("/api/v1/media/" + id), aliceToken, "{\"title\":\"" + "x".repeat(256) + "\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields[0].field").value("title"));
        call(get("/api/v1/media?q=SUNS"), aliceToken).andExpect(jsonPath("$.items", hasSize(1)));
        call(get("/api/v1/media?q=dawn"), aliceToken).andExpect(jsonPath("$.items", hasSize(0)));
    }

    @Test
    void bulkTags_areAllOrNothing() throws Exception {
        String a = upload(aliceToken, "a.jpg", "image/jpeg", jpeg(30, 20), null);
        String b = upload(aliceToken, "b.jpg", "image/jpeg", jpeg(31, 20), null);
        String bobs = upload(bobToken, "c.jpg", "image/jpeg", jpeg(32, 20), null);
        worker.drain();
        Number x = createTag("x");
        Number y = createTag("y");

        call(post("/api/v1/media/bulk/tags"), aliceToken,
                "{\"mediaIds\":[\"" + a + "\",\"" + bobs + "\"],\"add\":[" + x + "]}")
                .andExpect(status().isNotFound());
        call(get("/api/v1/media?tags=" + x), aliceToken).andExpect(jsonPath("$.items", hasSize(0)));

        call(post("/api/v1/media/bulk/tags"), aliceToken,
                "{\"mediaIds\":[\"" + a + "\",\"" + b + "\"],\"add\":[" + x + "," + y + "]}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.updated").value(2));
        call(post("/api/v1/media/bulk/tags"), aliceToken,
                "{\"mediaIds\":[\"" + b + "\"],\"remove\":[" + y + "]}")
                .andExpect(status().isOk());

        call(get("/api/v1/media?tags=" + x + "," + y + "&tagMode=any"), aliceToken)
                .andExpect(jsonPath("$.items", hasSize(2)));
        call(get("/api/v1/media?tags=" + x + "," + y + "&tagMode=all"), aliceToken)
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].id").value(a));
        call(get("/api/v1/media?untagged=true"), adminToken)
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].id").value(bobs));
        call(get("/api/v1/media?owner=others"), adminToken).andExpect(jsonPath("$.items", hasSize(3)));
        call(get("/api/v1/media?owner=" + bob.getId()), adminToken).andExpect(jsonPath("$.items", hasSize(1)));
    }

    @Test
    void ids_areAllOfTheCallersOwnMatches() throws Exception {
        Instant base = Instant.parse("2020-01-01T12:00:00Z");
        List<String> alices = new ArrayList<>();
        for (int i = 0; i < 120; i++) { // more than any page
            alices.add(saveReadyMedia(alice, base.minusSeconds(i)).getId().toString());
        }
        Media bobs = saveReadyMedia(bob, base);
        Media trashed = saveReadyMedia(alice, base.plusSeconds(60));
        trashed.setDeletedAt(base);
        mediaRepository.save(trashed);
        Media unfinished = saveReadyMedia(alice, base.plusSeconds(120));
        unfinished.setStatus(MediaStatus.UPLOADING);
        mediaRepository.save(unfinished);

        call(get("/api/v1/media/ids"), aliceToken).andExpect(status().isOk())
                .andExpect(jsonPath("$").value(alices));
        call(get("/api/v1/media/ids"), bobToken)
                .andExpect(jsonPath("$", contains(bobs.getId().toString())));
        // Admins see everything but can only tag their own items.
        call(get("/api/v1/media/ids"), adminToken).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));
        call(get("/api/v1/media/ids?owner=others"), aliceToken).andExpect(jsonPath("$", hasSize(0)));
        call(get("/api/v1/media/ids?type=VIDEO"), aliceToken).andExpect(jsonPath("$", hasSize(0)));

        // Filters narrow it like the listing, and the result can go straight to the bulk calls.
        Number tag = createTag("trip");
        call(post("/api/v1/media/bulk/tags"), aliceToken, "{\"mediaIds\":[\"" + alices.get(0) + "\",\""
                + alices.get(7) + "\"],\"add\":[" + tag + "]}").andExpect(status().isOk());
        call(get("/api/v1/media/ids?tags=" + tag), aliceToken)
                .andExpect(jsonPath("$", contains(alices.get(0), alices.get(7))));
        call(get("/api/v1/media/ids?untagged=true"), aliceToken).andExpect(jsonPath("$", hasSize(118)));
    }

    @Test
    void keysetPaging_isStableAndComplete() throws Exception {
        Instant base = Instant.parse("2020-01-01T12:00:00Z");
        List<UUID> expected = new ArrayList<>();
        // Several items share a capture time: the id breaks ties.
        for (int i = 0; i < 7; i++) {
            expected.add(saveReadyMedia(alice, base.minusSeconds(i / 2 * 60L)).getId());
        }
        expected.sort((p, q) -> {
            Instant tp = mediaRepository.findById(p).orElseThrow().getTakenAt();
            Instant tq = mediaRepository.findById(q).orElseThrow().getTakenAt();
            // PostgreSQL orders uuids byte-wise (= by their hex text), unlike UUID.compareTo
            return tp.equals(tq) ? q.toString().compareTo(p.toString()) : tq.compareTo(tp);
        });

        List<UUID> seen = new ArrayList<>();
        String cursor = null;
        int pages = 0;
        do {
            String body = call(get("/api/v1/media?size=3" + (cursor != null ? "&cursor=" + cursor : "")), aliceToken)
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            List<String> ids = JsonPath.read(body, "$.items[*].id");
            ids.forEach(id -> seen.add(UUID.fromString(id)));
            cursor = JsonPath.read(body, "$.nextCursor");
            if (pages++ == 0) {
                saveReadyMedia(alice, base.plusSeconds(3600)); // a newer item arriving mid-scroll is not mixed in
            }
        } while (cursor != null);

        assertThat(seen).isEqualTo(expected);
        assertThat(pages).isEqualTo(3);
        call(get("/api/v1/media?cursor=garbage"), aliceToken).andExpect(status().isBadRequest());
        call(get("/api/v1/media?size=101"), aliceToken).andExpect(status().isBadRequest());
    }

    @Test
    void upload_validationAbortAndChecksum() throws Exception {
        byte[] jpeg = jpeg(20, 20);
        call(post("/api/v1/uploads"), aliceToken, startBody("notes.txt", "text/plain", jpeg, null))
                .andExpect(status().isBadRequest());
        call(post("/api/v1/uploads"), aliceToken,
                "{\"filename\":\"a.jpg\",\"size\":10,\"mimeType\":\"image/jpeg\",\"sha256\":\"XYZ\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields[0].field").value("sha256"));

        // HEIC from Windows browsers arrives with no type: the extension decides.
        String start = call(post("/api/v1/uploads"), aliceToken, startBody("IMG_1.HEIC", "", jpeg, null))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.parts", hasSize(1)))
                .andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(start, "$.mediaId");
        call(get("/api/v1/media/" + id), bobToken).andExpect(status().isNotFound());
        call(delete("/api/v1/uploads/" + id), bobToken).andExpect(status().isNotFound());
        call(delete("/api/v1/uploads/" + id), aliceToken).andExpect(status().isNoContent());
        assertThat(mediaRepository.findById(UUID.fromString(id))).isEmpty();

        // Bytes that don't match the announced hash: stored, but processing fails for good.
        byte[] other = jpeg(21, 21);
        String bad = call(post("/api/v1/uploads"), aliceToken,
                "{\"filename\":\"b.jpg\",\"size\":" + other.length + ",\"mimeType\":\"image/jpeg\",\"sha256\":\""
                        + sha256(jpeg(22, 22)) + "\"}")
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String badId = JsonPath.read(bad, "$.mediaId");
        String etag = putPart(JsonPath.read(bad, "$.parts[0].url"), other);
        call(post("/api/v1/uploads/" + badId + "/complete"), aliceToken,
                "{\"parts\":[{\"partNumber\":2,\"etag\":" + etag + "}]}")
                .andExpect(status().isBadRequest());
        call(post("/api/v1/uploads/" + badId + "/complete"), aliceToken,
                "{\"parts\":[{\"partNumber\":1,\"etag\":\"\\\"0123456789abcdef0123456789abcdef\\\"\"}]}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("InvalidPart")));
        call(post("/api/v1/uploads/" + badId + "/complete"), aliceToken,
                "{\"parts\":[{\"partNumber\":1,\"etag\":" + etag + "}]}")
                .andExpect(status().isOk());
        call(post("/api/v1/uploads/" + badId + "/complete"), aliceToken,
                "{\"parts\":[{\"partNumber\":1,\"etag\":" + etag + "}]}")
                .andExpect(status().isBadRequest());
        worker.drain();
        Media failed = mediaRepository.findById(UUID.fromString(badId)).orElseThrow();
        assertThat(failed.getStatus()).isEqualTo(MediaStatus.FAILED);
        assertThat(failed.getProcessingError()).contains("checksum");
        // Failed items stay out of the shared library but the owner still sees them.
        call(get("/api/v1/media/" + badId), aliceToken).andExpect(jsonPath("$.status").value("FAILED"));
    }

    @Test
    void sensitiveItems_giveNothingAwayUntilThePinIsEntered() throws Exception {
        String id = upload(aliceToken, "secret.jpg", "image/jpeg", jpeg(64, 48), null);
        String plain = upload(aliceToken, "plain.jpg", "image/jpeg", jpeg(65, 48), null);
        worker.drain();
        call(patch("/api/v1/media/" + id), aliceToken, "{\"title\":\"Surprise\"}").andExpect(status().isOk());

        // Without a PIN the owner could never open them again.
        markSensitive(aliceToken, true, id).andExpect(status().isBadRequest());
        setPin(aliceToken, "{\"pin\":\"12a4\"}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields[0].field").value("pin"));
        setPin(aliceToken, "{\"pin\":\"2468\"}").andExpect(status().isNoContent());
        call(get("/api/v1/users/me"), aliceToken).andExpect(jsonPath("$.pinSet").value(true));
        markSensitive(aliceToken, true, id).andExpect(status().isOk()).andExpect(jsonPath("$.updated").value(1));

        // Every way to an item's picture: no URL, no title, no file name.
        for (String path : List.of("/api/v1/media?sensitive=true", "/api/v1/media/days?sensitive=true",
                "/api/v1/media/summaries?ids=" + id)) {
            call(get(path), aliceToken).andExpect(status().isOk())
                    .andExpect(jsonPath("$..locked").value(contains(true)))
                    .andExpect(jsonPath("$..sensitive").value(contains(true)))
                    .andExpect(content().string(not(containsString("http"))))
                    .andExpect(content().string(not(containsString("Surprise"))))
                    .andExpect(content().string(not(containsString("secret"))));
        }
        call(get("/api/v1/media"), aliceToken).andExpect(jsonPath("$.items", hasSize(2)))
                .andExpect(jsonPath("$.items[?(@.id=='" + plain + "')].locked").value(contains(false)));
        call(get("/api/v1/media?q=surprise"), aliceToken).andExpect(jsonPath("$.items", hasSize(0)));
        call(get("/api/v1/media/ids?q=secret"), aliceToken).andExpect(jsonPath("$", hasSize(0)));
        call(get("/api/v1/media/" + id), aliceToken).andExpect(status().isLocked())
                .andExpect(jsonPath("$.message").value("This item is sensitive. Enter your PIN to see it"));
        call(patch("/api/v1/media/" + id), aliceToken, "{\"title\":\"x\"}").andExpect(status().isLocked());
        call(put("/api/v1/media/" + id + "/tags"), aliceToken, "{\"tagIds\":[]}").andExpect(status().isLocked());
        call(post("/api/v1/media/" + id + "/restore"), aliceToken).andExpect(status().isLocked());
        // Someone at an unattended screen can't simply unmark it.
        markSensitive(aliceToken, false, id).andExpect(status().isLocked());
        // Admins are held to it too, with their own PIN.
        call(get("/api/v1/media/" + id), adminToken).andExpect(status().isLocked());
        call(put("/api/v1/admin/media/" + id + "/owner"), adminToken, "{\"ownerId\":" + bob.getId() + "}")
                .andExpect(status().isLocked());
        assertThat(mediaRepository.findById(UUID.fromString(id)).orElseThrow())
                .satisfies(m -> assertThat(m.getTitle()).isEqualTo("Surprise"))
                .satisfies(m -> assertThat(m.isSensitive()).isTrue());

        // An access token isn't an unlock token, nor the other way round, and one user's doesn't work for another.
        callUnlocked(get("/api/v1/media/" + id), aliceToken, aliceToken).andExpect(status().isLocked());
        String unlock = unlock(aliceToken, "2468");
        call(get("/api/v1/media"), unlock).andExpect(status().isUnauthorized());
        callUnlocked(get("/api/v1/media/" + id), adminToken, unlock).andExpect(status().isLocked());

        callUnlocked(get("/api/v1/media/" + id), aliceToken, unlock).andExpect(status().isOk())
                .andExpect(jsonPath("$.sensitive").value(true)).andExpect(jsonPath("$.title").value("Surprise"))
                .andExpect(jsonPath("$.previewUrl").isString());
        callUnlocked(get("/api/v1/media?q=surprise"), aliceToken, unlock)
                .andExpect(jsonPath("$.items[0].locked").value(false))
                .andExpect(jsonPath("$.items[0].sensitive").value(true))
                .andExpect(jsonPath("$.items[0].thumbUrl").isString());
        markSensitive(bobToken, true, plain).andExpect(status().isBadRequest());
        callUnlocked(post("/api/v1/media/bulk/sensitive").contentType(MediaType.APPLICATION_JSON)
                .content("{\"mediaIds\":[\"" + id + "\"],\"sensitive\":false}"), aliceToken, unlock)
                .andExpect(status().isOk());
        call(get("/api/v1/media/" + id), aliceToken).andExpect(status().isOk());
    }

    @Test
    void sensitiveItems_onlyTheOwnerMarksThem() throws Exception {
        String a = upload(aliceToken, "a.jpg", "image/jpeg", jpeg(33, 20), null);
        String bobs = upload(bobToken, "b.jpg", "image/jpeg", jpeg(34, 20), null);
        worker.drain();
        setPin(aliceToken, "{\"pin\":\"2468\"}");
        setPin(adminToken, "{\"pin\":\"1357\"}");
        markSensitive(aliceToken, true, a, bobs).andExpect(status().isNotFound());
        markSensitive(adminToken, true, a).andExpect(status().isForbidden());
        call(get("/api/v1/media?sensitive=true"), adminToken).andExpect(jsonPath("$.items", hasSize(0)));
    }

    @Test
    void pin_guessesAreLimited_andChangingItTakesThePinOrPassword() throws Exception {
        call(post("/api/v1/users/me/unlock"), aliceToken, "{\"pin\":\"0000\"}").andExpect(status().isBadRequest());
        setPin(aliceToken, "{\"pin\":\"2468\"}").andExpect(status().isNoContent());
        setPin(aliceToken, "{\"pin\":\"1111\"}").andExpect(status().isBadRequest());
        setPin(aliceToken, "{\"pin\":\"1111\",\"currentPin\":\"9999\"}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Current PIN is incorrect"));
        setPin(aliceToken, "{\"pin\":\"1111\",\"currentPin\":\"2468\"}").andExpect(status().isNoContent());
        setPin(aliceToken, "{\"pin\":\"3333\",\"password\":\"" + PASSWORD + "\"}").andExpect(status().isNoContent());

        for (int i = 0; i < 5; i++) {
            call(post("/api/v1/users/me/unlock"), aliceToken, "{\"pin\":\"0000\"}")
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value("PIN is incorrect"));
        }
        call(post("/api/v1/users/me/unlock"), aliceToken, "{\"pin\":\"3333\"}")
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.message").value(containsString("PIN attempts")));
        login("alice@example.com"); // signing in still works
    }

    // --- helpers ---

    private ResultActions setPin(String token, String json) throws Exception {
        return call(put("/api/v1/users/me/pin"), token, json);
    }

    private String unlock(String token, String pin) throws Exception {
        return JsonPath.read(call(post("/api/v1/users/me/unlock"), token, "{\"pin\":\"" + pin + "\"}")
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.unlockToken");
    }

    private ResultActions markSensitive(String token, boolean sensitive, String... ids) throws Exception {
        return call(post("/api/v1/media/bulk/sensitive"), token,
                "{\"mediaIds\":[\"" + String.join("\",\"", ids) + "\"],\"sensitive\":" + sensitive + "}");
    }

    private ResultActions callUnlocked(MockHttpServletRequestBuilder request, String token, String unlockToken)
            throws Exception {
        return call(request.header("X-Unlock-Token", unlockToken), token);
    }

    /** The browser's side of an upload: start, PUT the single part to S3, complete. */
    private String upload(String token, String filename, String mime, byte[] bytes, Instant lastModified)
            throws Exception {
        String start = call(post("/api/v1/uploads"), token, startBody(filename, mime, bytes, lastModified))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(start, "$.mediaId");
        String etag = putPart(JsonPath.read(start, "$.parts[0].url"), bytes);
        call(post("/api/v1/uploads/" + id + "/complete"), token,
                "{\"parts\":[{\"partNumber\":1,\"etag\":" + etag + "}]}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PROCESSING"));
        return id;
    }

    /** @return the ETag header as a JSON string literal (S3 returns it quoted) */
    private static String putPart(String url, byte[] bytes) throws Exception {
        HttpResponse<Void> response = HTTP.send(HttpRequest.newBuilder(URI.create(url))
                .PUT(HttpRequest.BodyPublishers.ofByteArray(bytes)).build(), HttpResponse.BodyHandlers.discarding());
        assertThat(response.statusCode()).isEqualTo(200);
        String etag = response.headers().firstValue("ETag").orElseThrow();
        return "\"" + etag.replace("\"", "\\\"") + "\"";
    }

    private static HttpResponse<byte[]> fetch(String url) throws Exception {
        return HTTP.send(HttpRequest.newBuilder(URI.create(url)).GET().build(),
                HttpResponse.BodyHandlers.ofByteArray());
    }

    private static String startBody(String filename, String mime, byte[] bytes, Instant lastModified)
            throws Exception {
        return "{\"filename\":\"" + filename + "\",\"size\":" + bytes.length + ",\"mimeType\":\"" + mime
                + "\",\"sha256\":\"" + sha256(bytes) + "\""
                + (lastModified != null ? ",\"lastModified\":\"" + lastModified + "\"" : "") + "}";
    }

    private Number createTag(String name) throws Exception {
        return JsonPath.read(call(post("/api/v1/tags"), aliceToken, "{\"name\":\"" + name + "\"}")
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");
    }

    private Media saveReadyMedia(User owner, Instant takenAt) {
        UUID id = UUID.randomUUID();
        Media media = Media.builder()
                .id(id).owner(owner).type(com.narvalo.photoservice.entity.MediaType.PHOTO)
                .status(MediaStatus.READY).sha256(sha256(id.toString().getBytes())).sizeBytes(1)
                .mimeType("image/jpeg").originalFilename(id + ".jpg").originalKey("originals/test/" + id + ".jpg")
                .takenAt(takenAt).takenAtSource(TakenAtSource.EXIF).createdAt(takenAt).updatedAt(takenAt)
                .build();
        return mediaRepository.save(media);
    }

    /** A JPEG with a gradient, so every size hashes differently. */
    private static byte[] jpeg(int width, int height) throws Exception {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setPaint(new java.awt.GradientPaint(0, 0, Color.ORANGE, width, height, Color.BLUE));
        g.fillRect(0, 0, width, height);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "jpg", out);
        return out.toByteArray();
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private ResultActions call(MockHttpServletRequestBuilder request, String token) throws Exception {
        return mockMvc.perform(request.header("Authorization", "Bearer " + token));
    }

    private ResultActions call(MockHttpServletRequestBuilder request, String token, String json) throws Exception {
        return mockMvc.perform(request.header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private User saveUser(String email, String name, UserRole role) {
        return userRepository.save(User.builder()
                .email(email).displayName(name).passwordHash(passwordEncoder.encode(PASSWORD))
                .role(role).enabled(true).build());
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
