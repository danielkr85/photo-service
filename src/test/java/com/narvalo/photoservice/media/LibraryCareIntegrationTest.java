package com.narvalo.photoservice.media;

import com.jayway.jsonpath.JsonPath;
import com.narvalo.photoservice.IntegrationTest;
import com.narvalo.photoservice.entity.JobStatus;
import com.narvalo.photoservice.entity.Media;
import com.narvalo.photoservice.entity.MediaDerivative;
import com.narvalo.photoservice.entity.MediaStatus;
import com.narvalo.photoservice.entity.TakenAtSource;
import com.narvalo.photoservice.entity.User;
import com.narvalo.photoservice.entity.UserGroup;
import com.narvalo.photoservice.entity.UserRole;
import com.narvalo.photoservice.processing.ProcessingProperties;
import com.narvalo.photoservice.processing.ProcessingWorker;
import com.narvalo.photoservice.processing.TrashPurger;
import com.narvalo.photoservice.repository.GroupRepository;
import com.narvalo.photoservice.repository.MediaDerivativeRepository;
import com.narvalo.photoservice.repository.MediaRepository;
import com.narvalo.photoservice.repository.ProcessingJobRepository;
import com.narvalo.photoservice.repository.UserRepository;
import com.narvalo.photoservice.security.TestDatabase;
import com.narvalo.photoservice.storage.ObjectStorage;
import com.narvalo.photoservice.usage.UsageMeter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Random;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Trash and purge, timeline and filters, failed jobs, ownership transfer, similar photos and RAW previews. */
@IntegrationTest
class LibraryCareIntegrationTest {

    private static final String PASSWORD = "integration-password";
    private static final HttpClient HTTP = HttpClient.newHttpClient();

    @Autowired private WebApplicationContext context;
    @Autowired private UserRepository userRepository;
    @Autowired private GroupRepository groupRepository;
    @Autowired private MediaRepository mediaRepository;
    @Autowired private MediaDerivativeRepository derivativeRepository;
    @Autowired private ProcessingJobRepository jobRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private ProcessingWorker worker;
    @Autowired private TrashPurger purger;
    @Autowired private ObjectStorage storage;
    @Autowired private UsageMeter usageMeter;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private ProcessingProperties processingProperties;

    private MockMvc mockMvc;
    private User alice;
    private User bob;
    private String aliceToken;
    private String bobToken;
    private String adminToken;
    private Long familyId;

    @BeforeEach
    void setUp() throws Exception {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        TestDatabase.clear(context);
        saveUser("admin@example.com", "Admin", UserRole.ADMIN);
        alice = saveUser("alice@example.com", "Alice", UserRole.USER);
        bob = saveUser("bob@example.com", "Bob", UserRole.USER);
        UserGroup family = UserGroup.builder().name("Family").build();
        family.getMembers().add(bob);
        familyId = groupRepository.save(family).getId();
        aliceToken = login("alice@example.com");
        bobToken = login("bob@example.com");
        adminToken = login("admin@example.com");
    }

    @Test
    void trash_hidesTheItemUntilRestored() throws Exception {
        byte[] bytes = picture(1, 300, 200);
        String id = upload(aliceToken, "a.jpg", bytes);
        worker.drain();
        shareWithFamily(id);
        call(get("/api/v1/media/" + id), bobToken).andExpect(status().isOk())
                .andExpect(jsonPath("$.canTrash").value(false));

        call(delete("/api/v1/media/" + id), bobToken).andExpect(status().isForbidden());
        call(delete("/api/v1/media/" + id), aliceToken).andExpect(status().isNoContent());

        call(get("/api/v1/media"), aliceToken).andExpect(jsonPath("$.items", hasSize(0)));
        call(get("/api/v1/media?trash=true"), aliceToken)
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].purgeAt").isString());
        // Members of the group lose it completely; the owner still sees it but must restore it to edit it.
        call(get("/api/v1/media/" + id), bobToken).andExpect(status().isNotFound());
        call(get("/api/v1/media?trash=true"), bobToken).andExpect(jsonPath("$.items", hasSize(0)));
        call(post("/api/v1/media/" + id + "/restore"), bobToken).andExpect(status().isNotFound());
        call(patch("/api/v1/media/" + id), aliceToken, "{\"title\":\"x\"}").andExpect(status().isBadRequest());
        call(get("/api/v1/media/" + id), aliceToken)
                .andExpect(jsonPath("$.canEdit").value(false))
                .andExpect(jsonPath("$.canTrash").value(true))
                .andExpect(jsonPath("$.deletedAt").isString());

        // The same file can't come in twice, so the owner is told where it is.
        call(post("/api/v1/uploads"), aliceToken, startBody("again.jpg", bytes))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(containsString("in the trash")))
                .andExpect(jsonPath("$.existingMediaId").value(id));

        call(post("/api/v1/media/" + id + "/restore"), aliceToken)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.deletedAt").doesNotExist())
                .andExpect(jsonPath("$.canEdit").value(true));
        call(get("/api/v1/media/" + id), bobToken).andExpect(status().isOk());
    }

    @Test
    void bulkTrash_isAllOrNothing_andAdminsMayTrashAnything() throws Exception {
        Media hers = saveReady(alice, Instant.parse("2020-01-01T00:00:00Z"));
        Media his = saveReady(bob, Instant.parse("2020-01-02T00:00:00Z"));
        String both = "{\"mediaIds\":[\"" + hers.getId() + "\",\"" + his.getId() + "\"]}";

        call(post("/api/v1/media/bulk/trash"), aliceToken, both).andExpect(status().isNotFound());
        assertThat(mediaRepository.findById(hers.getId()).orElseThrow().getDeletedAt()).isNull();

        call(post("/api/v1/media/bulk/trash"), adminToken, both).andExpect(jsonPath("$.updated").value(2));
        call(post("/api/v1/media/bulk/trash"), adminToken, both).andExpect(jsonPath("$.updated").value(0));
        call(get("/api/v1/media?trash=true"), adminToken).andExpect(jsonPath("$.items", hasSize(2)));
        call(get("/api/v1/media?trash=true"), aliceToken).andExpect(jsonPath("$.items", hasSize(1)));
        call(post("/api/v1/media/bulk/restore"), adminToken, both).andExpect(jsonPath("$.updated").value(2));
    }

    @Test
    void purge_removesFilesAndRowsOnlyAfterTheRetentionPeriod() throws Exception {
        String old = upload(aliceToken, "old.jpg", picture(2, 300, 200));
        String recent = upload(aliceToken, "recent.jpg", picture(3, 300, 200));
        worker.drain();
        call(post("/api/v1/media/bulk/trash"), aliceToken,
                "{\"mediaIds\":[\"" + old + "\",\"" + recent + "\"]}").andExpect(status().isOk());
        Media expired = mediaRepository.findById(UUID.fromString(old)).orElseThrow();
        expired.setDeletedAt(Instant.now().minus(Duration.ofDays(31)));
        mediaRepository.save(expired);
        List<String> keys = derivativeRepository.findByMediaId(expired.getId()).stream()
                .map(MediaDerivative::getS3Key).toList();
        assertThat(keys).hasSize(2);

        assertThat(purger.purgeExpired()).isEqualTo(1);

        assertThat(mediaRepository.findById(expired.getId())).isEmpty();
        assertThat(storage.size(expired.getOriginalKey())).isEqualTo(-1);
        assertThat(keys).allSatisfy(key -> assertThat(storage.size(key)).isEqualTo(-1));
        Media kept = mediaRepository.findById(UUID.fromString(recent)).orElseThrow();
        assertThat(storage.size(kept.getOriginalKey())).isPositive();
    }

    @Test
    void timeline_countsVisibleItemsPerMonthAndItsCursorsJumpThere() throws Exception {
        saveReady(alice, Instant.parse("2022-08-01T00:00:00Z")); // first instant of August
        Media lastOfJuly = saveReady(alice, Instant.parse("2022-07-31T23:59:59Z"));
        saveReady(alice, Instant.parse("2022-07-01T00:00:00Z"));
        saveReady(alice, Instant.parse("2019-01-15T12:00:00Z"));
        saveReady(bob, Instant.parse("2021-01-15T12:00:00Z")); // not visible to Alice

        String body = call(get("/api/v1/media/timeline"), aliceToken)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(3)))
                .andExpect(jsonPath("$[0].month").value("2022-08"))
                .andExpect(jsonPath("$[1].month").value("2022-07"))
                .andExpect(jsonPath("$[1].count").value(2))
                .andExpect(jsonPath("$[2].month").value("2019-01"))
                .andReturn().getResponse().getContentAsString();
        String july = JsonPath.read(body, "$[1].cursor");
        assertThat(july).isEqualTo("2022-08-01");
        call(get("/api/v1/media/days").param("cursor", july), aliceToken)
                .andExpect(jsonPath("$.days", hasSize(3)))
                .andExpect(jsonPath("$.days[0].date").value("2022-07-31"))
                .andExpect(jsonPath("$.days[0].items[0].id").value(lastOfJuly.getId().toString()));

        call(get("/api/v1/media/timeline?to=2020-01-01"), aliceToken).andExpect(jsonPath("$", hasSize(1)));
        call(get("/api/v1/media/timeline"), adminToken).andExpect(jsonPath("$", hasSize(4)));
    }

    @Test
    void days_countEveryItemShowAStableSample_andPageByDay() throws Exception {
        List<String> busyDay = new java.util.ArrayList<>();
        for (int i = 0; i < 12; i++) {
            busyDay.add(saveReady(alice, Instant.parse("2023-05-20T08:00:00Z").plusSeconds(i * 60L)).getId().toString());
        }
        Media quiet = saveReady(alice, Instant.parse("2023-05-18T10:00:00Z"));
        saveReady(alice, Instant.parse("2023-05-01T10:00:00Z"));
        saveReady(bob, Instant.parse("2023-05-19T10:00:00Z")); // not visible to Alice

        String first = call(get("/api/v1/media/days?days=2&sample=5"), aliceToken)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.days", hasSize(2)))
                .andExpect(jsonPath("$.days[0].date").value("2023-05-20"))
                .andExpect(jsonPath("$.days[0].count").value(12))
                .andExpect(jsonPath("$.days[0].items", hasSize(5)))
                .andExpect(jsonPath("$.days[1].date").value("2023-05-18"))
                .andExpect(jsonPath("$.days[1].count").value(1))
                .andExpect(jsonPath("$.days[1].items[0].id").value(quiet.getId().toString()))
                .andExpect(jsonPath("$.nextCursor").value("2023-05-18"))
                .andReturn().getResponse().getContentAsString();
        List<String> sample = JsonPath.read(first, "$.days[0].items[*].id");
        List<String> takenAt = JsonPath.read(first, "$.days[0].items[*].takenAt");
        assertThat(busyDay).containsAll(sample);
        assertThat(takenAt).isSortedAccordingTo(java.util.Comparator.reverseOrder()); // shown newest first
        // The same sample every time, so browsers reuse the thumbnails.
        String again = call(get("/api/v1/media/days?days=2&sample=5"), aliceToken)
                .andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<List<String>>read(again, "$.days[0].items[*].id")).isEqualTo(sample);

        call(get("/api/v1/media/days?days=2&sample=5&cursor=2023-05-18"), aliceToken)
                .andExpect(jsonPath("$.days", hasSize(1)))
                .andExpect(jsonPath("$.days[0].date").value("2023-05-01"))
                .andExpect(jsonPath("$.nextCursor").doesNotExist());
        // Filters apply; a whole day is the listing with from = to = that day.
        call(get("/api/v1/media/days?type=VIDEO"), aliceToken).andExpect(jsonPath("$.days", hasSize(0)));
        call(get("/api/v1/media?from=2023-05-20&to=2023-05-20&size=100"), aliceToken)
                .andExpect(jsonPath("$.items", hasSize(12)));
        call(get("/api/v1/media/days?days=0"), aliceToken).andExpect(status().isBadRequest());
        call(get("/api/v1/media/days?cursor=yesterday"), aliceToken).andExpect(status().isBadRequest());
    }

    @Test
    void summaries_refreshManyItemsAtOnce_leavingOutWhatTheCallerCantSee() throws Exception {
        Media mine = saveReady(alice, Instant.parse("2023-01-01T00:00:00Z"));
        Media bobs = saveReady(bob, Instant.parse("2023-01-02T00:00:00Z"));
        call(get("/api/v1/media/summaries").param("ids", mine.getId() + "," + bobs.getId()), aliceToken)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id").value(mine.getId().toString()))
                .andExpect(jsonPath("$[0].status").value("READY"));
        call(get("/api/v1/media/summaries").param("ids", "not-a-uuid"), aliceToken)
                .andExpect(status().isBadRequest());
    }

    @Test
    void cameraAndLocationFilters_andFacetsStayWithinWhatTheCallerSees() throws Exception {
        Media phone = saveReady(alice, Instant.parse("2022-01-01T00:00:00Z"));
        phone.setCameraModel("Pixel 8");
        phone.setLatitude(0.0); // on the equator is still a location
        phone.setLongitude(10.0);
        mediaRepository.save(phone);
        Media camera = saveReady(alice, Instant.parse("2022-01-02T00:00:00Z"));
        camera.setCameraModel("EOS R6");
        mediaRepository.save(camera);
        Media bobs = saveReady(bob, Instant.parse("2022-01-03T00:00:00Z"));
        bobs.setCameraModel("Secret Cam");
        mediaRepository.save(bobs);

        call(get("/api/v1/media/facets"), aliceToken)
                .andExpect(jsonPath("$.cameras", org.hamcrest.Matchers.contains("EOS R6", "Pixel 8")));
        call(get("/api/v1/media").param("camera", "Pixel 8"), aliceToken)
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].id").value(phone.getId().toString()));
        call(get("/api/v1/media?hasLocation=true"), aliceToken)
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].id").value(phone.getId().toString()));
        call(get("/api/v1/media?from=nonsense"), aliceToken).andExpect(status().isBadRequest());
    }

    @Test
    void failedJobs_areListedAndCanBeRetried() throws Exception {
        String id = upload(aliceToken, "broken.jpg", "this is not a picture".getBytes());
        worker.drain();
        call(get("/api/v1/admin/jobs"), aliceToken).andExpect(status().isForbidden());

        String body = call(get("/api/v1/admin/jobs"), adminToken)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].mediaId").value(id))
                .andExpect(jsonPath("$.items[0].originalFilename").value("broken.jpg"))
                .andExpect(jsonPath("$.items[0].ownerName").value("Alice"))
                .andExpect(jsonPath("$.items[0].error").isString())
                .andExpect(jsonPath("$.counts.FAILED").value(1))
                .andExpect(jsonPath("$.counts.PENDING").value(0))
                .andReturn().getResponse().getContentAsString();
        Number jobId = JsonPath.read(body, "$.items[0].id");

        // The details say where and why it failed, attempt by attempt.
        call(get("/api/v1/admin/jobs/" + jobId), aliceToken).andExpect(status().isForbidden());
        call(get("/api/v1/admin/jobs/" + jobId), adminToken)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.originalFilename").value("broken.jpg"))
                .andExpect(jsonPath("$.mediaType").value("PHOTO"))
                .andExpect(jsonPath("$.sizeBytes").value(21))
                .andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.history", hasSize(1)))
                .andExpect(jsonPath("$.history[0].attempt").value(1))
                .andExpect(jsonPath("$.history[0].outcome").value("FAILED"))
                .andExpect(jsonPath("$.history[0].stage").isString())
                .andExpect(jsonPath("$.history[0].error").isString())
                .andExpect(jsonPath("$.history[0].timings.download").isNumber())
                .andExpect(jsonPath("$.history[0].bytesDownloaded").value(21));
        call(get("/api/v1/admin/jobs/999999"), adminToken).andExpect(status().isNotFound());

        call(post("/api/v1/admin/jobs/" + jobId + "/retry"), adminToken).andExpect(status().isNoContent());
        call(post("/api/v1/admin/jobs/" + jobId + "/retry"), adminToken).andExpect(status().isBadRequest());
        assertThat(jobRepository.findById(jobId.longValue()).orElseThrow().getStatus()).isEqualTo(JobStatus.PENDING);
        call(get("/api/v1/media/" + id), aliceToken).andExpect(jsonPath("$.status").value("PROCESSING"));

        worker.drain(); // still broken
        call(get("/api/v1/admin/jobs/" + jobId), adminToken).andExpect(jsonPath("$.history", hasSize(2)));
        call(post("/api/v1/admin/jobs/retry"), adminToken).andExpect(jsonPath("$.updated").value(1));
        worker.drain();
        // Once it is in the trash there is nothing left to fix.
        call(delete("/api/v1/media/" + id), aliceToken).andExpect(status().isNoContent());
        call(get("/api/v1/admin/jobs"), adminToken)
                .andExpect(jsonPath("$.items", hasSize(0)))
                .andExpect(jsonPath("$.counts.FAILED").value(0));
    }

    @Test
    void processedUpload_recordsTimings_statistics_andCloudUsage() throws Exception {
        usageMeter.flush();
        jdbc.update("delete from usage_daily");
        byte[] bytes = picture(7, 1200, 800);
        String id = upload(aliceToken, "timed.jpg", bytes);
        worker.drain();

        Number jobId = JsonPath.read(call(get("/api/v1/admin/jobs?status=DONE"), adminToken)
                .andReturn().getResponse().getContentAsString(), "$.items[0].id");
        call(get("/api/v1/admin/jobs/" + jobId), adminToken)
                .andExpect(jsonPath("$.mediaId").value(id))
                .andExpect(jsonPath("$.history", hasSize(1)))
                .andExpect(jsonPath("$.history[0].outcome").value("DONE"))
                .andExpect(jsonPath("$.history[0].error").doesNotExist())
                .andExpect(jsonPath("$.history[0].timings.download").isNumber())
                .andExpect(jsonPath("$.history[0].timings.resize").isNumber())
                .andExpect(jsonPath("$.history[0].timings.upload").isNumber())
                .andExpect(jsonPath("$.history[0].bytesDownloaded").value(bytes.length))
                .andExpect(jsonPath("$.history[0].bytesUploaded").value(org.hamcrest.Matchers.greaterThan(0)));

        call(get("/api/v1/admin/jobs/stats"), aliceToken).andExpect(status().isForbidden());
        call(get("/api/v1/admin/jobs/stats"), adminToken)
                .andExpect(jsonPath("$.doneLastHour").value(1))
                .andExpect(jsonPath("$.pending").value(0))
                .andExpect(jsonPath("$.byType[0].type").value("PHOTO"))
                .andExpect(jsonPath("$.byType[0].count").value(1))
                .andExpect(jsonPath("$.averageStageMs.download").isNumber())
                .andExpect(jsonPath("$.etaMinutes").value(0));

        call(get("/api/v1/admin/usage"), aliceToken).andExpect(status().isForbidden());
        call(get("/api/v1/admin/usage"), adminToken)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.storage.originals.count").value(1))
                .andExpect(jsonPath("$.storage.originals.bytes").value(bytes.length))
                .andExpect(jsonPath("$.storage.derivatives.count").value(2))
                .andExpect(jsonPath("$.periods[0].label").value("This month"))
                .andExpect(jsonPath("$.periods[0].browserUploadParts").value(1))
                .andExpect(jsonPath("$.periods[0].browserUploadedBytes").value(bytes.length))
                // create + complete the upload, two derivative PUTs
                .andExpect(jsonPath("$.periods[0].writeRequests").value(org.hamcrest.Matchers.greaterThanOrEqualTo(4)))
                .andExpect(jsonPath("$.periods[0].readRequests").value(org.hamcrest.Matchers.greaterThanOrEqualTo(2)))
                .andExpect(jsonPath("$.periods[0].downloadedBytes").value(org.hamcrest.Matchers.greaterThanOrEqualTo(bytes.length)))
                .andExpect(jsonPath("$.periods[0].transferCost").value(0.0))
                .andExpect(jsonPath("$.days", hasSize(30)))
                .andExpect(jsonPath("$.prices.freeTransferGb").value(100.0))
                .andExpect(jsonPath("$.prices.custom").value(false));

        // Admins correct the prices; estimates follow at once, and a reset goes back to the configured ones.
        String prices = "{\"storagePerGbMonth\":0.0125,\"writePer1000\":1000,\"readPer1000\":0.0004,"
                + "\"transferOutPerGb\":0.09,\"freeTransferGb\":0}";
        call(put("/api/v1/admin/usage/prices"), aliceToken, prices).andExpect(status().isForbidden());
        call(put("/api/v1/admin/usage/prices"), adminToken, prices.replace("0.0125", "-1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields[0].field").value("storagePerGbMonth"));
        call(put("/api/v1/admin/usage/prices"), adminToken, prices)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.prices.custom").value(true))
                .andExpect(jsonPath("$.prices.storagePerGbMonth").value(0.0125))
                .andExpect(jsonPath("$.prices.updatedAt").isString())
                .andExpect(jsonPath("$.defaults.storagePerGbMonth").value(0.023))
                .andExpect(jsonPath("$.periods[0].requestCost").value(org.hamcrest.Matchers.greaterThan(1.0)))
                .andExpect(jsonPath("$.periods[0].transferCost").value(org.hamcrest.Matchers.greaterThanOrEqualTo(0.0)));
        call(get("/api/v1/admin/usage"), adminToken).andExpect(jsonPath("$.prices.custom").value(true));
        call(delete("/api/v1/admin/usage/prices"), adminToken)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.prices.custom").value(false))
                .andExpect(jsonPath("$.prices.storagePerGbMonth").value(0.023));
    }

    @Test
    void adminTransfersOwnership_whichAlsoUnblocksDeletingTheUser() throws Exception {
        Media media = saveReady(alice, Instant.parse("2022-01-01T00:00:00Z"));
        String url = "/api/v1/admin/media/" + media.getId() + "/owner";

        call(delete("/api/v1/admin/users/" + alice.getId()), adminToken)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(containsString("still owns")));
        call(put(url), aliceToken, "{\"ownerId\":" + bob.getId() + "}").andExpect(status().isForbidden());
        call(put(url), adminToken, "{\"ownerId\":999999}").andExpect(status().isNotFound());
        call(put(url), adminToken, "{}").andExpect(status().isBadRequest());
        call(put(url), adminToken, "{\"ownerId\":" + bob.getId() + "}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.owner.displayName").value("Bob"));

        call(get("/api/v1/media/" + media.getId()), aliceToken).andExpect(status().isNotFound());
        call(get("/api/v1/media/" + media.getId()), bobToken).andExpect(jsonPath("$.canEdit").value(true));
        call(delete("/api/v1/admin/users/" + alice.getId()), adminToken).andExpect(status().isNoContent());
    }

    @Test
    void similarPhotos_findsResizedCopiesButNotOtherPictures() throws Exception {
        String large = upload(aliceToken, "large.jpg", picture(7, 1200, 800));
        String small = upload(bobToken, "small.jpg", picture(7, 600, 400));
        upload(aliceToken, "other.jpg", picture(8, 1200, 800));
        worker.drain();

        call(get("/api/v1/admin/media/similar"), aliceToken).andExpect(status().isForbidden());
        call(get("/api/v1/admin/media/similar?distance=11"), adminToken).andExpect(status().isBadRequest());
        call(get("/api/v1/admin/media/similar"), adminToken)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalGroups").value(1))
                .andExpect(jsonPath("$.groups[0].photos", hasSize(2)))
                .andExpect(jsonPath("$.groups[0].photos[0].id").value(large))
                .andExpect(jsonPath("$.groups[0].photos[1].id").value(small))
                .andExpect(jsonPath("$.groups[0].photos[1].ownerName").value("Bob"))
                .andExpect(jsonPath("$.groups[0].photos[0].thumbUrl").isString());

        // A sensitive one keeps its place, without its name or picture.
        call(put("/api/v1/users/me/pin"), bobToken, "{\"pin\":\"2468\"}").andExpect(status().isNoContent());
        call(post("/api/v1/media/bulk/sensitive"), bobToken, "{\"mediaIds\":[\"" + small + "\"],\"sensitive\":true}")
                .andExpect(status().isOk());
        call(get("/api/v1/admin/media/similar"), adminToken)
                .andExpect(jsonPath("$.groups[0].photos[1].locked").value(true))
                .andExpect(jsonPath("$.groups[0].photos[1].thumbUrl").doesNotExist())
                .andExpect(jsonPath("$.groups[0].photos[1].originalFilename").doesNotExist())
                .andExpect(jsonPath("$.groups[0].photos[0].thumbUrl").isString());

        call(delete("/api/v1/media/" + small), adminToken).andExpect(status().isNoContent());
        call(get("/api/v1/admin/media/similar"), adminToken).andExpect(jsonPath("$.totalGroups").value(0));
    }

    @Test
    void similarPhotos_discardedSuggestionStaysAwayUntilBroughtBack() throws Exception {
        String large = upload(aliceToken, "large.jpg", picture(7, 1200, 800));
        String small = upload(bobToken, "small.jpg", picture(7, 600, 400));
        worker.drain();
        shareWithFamily(large);
        String both = "{\"mediaIds\":[\"" + large + "\",\"" + small + "\"]}";
        String dismissals = "/api/v1/admin/media/similar/dismissals";
        String day = mediaRepository.findById(UUID.fromString(large)).orElseThrow().getTakenAt()
                .atZone(processingProperties.defaultZone()).toLocalDate().toString();
        call(get("/api/v1/admin/media/similar"), adminToken)
                .andExpect(jsonPath("$.groups[0].dismissalId").doesNotExist())
                .andExpect(jsonPath("$.groups[0].mediaIds", hasSize(2)))
                .andExpect(jsonPath("$.groups[0].photos[0].tags[0].name").value("shared"))
                .andExpect(jsonPath("$.groups[0].photos[0].day").value(day));

        call(post(dismissals), aliceToken, both).andExpect(status().isForbidden());
        call(post(dismissals), adminToken, "{\"mediaIds\":[\"" + large + "\"]}").andExpect(status().isBadRequest());
        call(post(dismissals), adminToken, "{\"mediaIds\":[\"" + large + "\",\"" + UUID.randomUUID() + "\"]}")
                .andExpect(status().isNotFound());
        Number id = JsonPath.read(call(post(dismissals), adminToken, both).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.id");

        call(get("/api/v1/admin/media/similar?distance=10"), adminToken)
                .andExpect(jsonPath("$.totalGroups").value(0));
        call(get(dismissals), adminToken)
                .andExpect(jsonPath("$.totalGroups").value(1))
                .andExpect(jsonPath("$.groups[0].dismissalId").value(id))
                .andExpect(jsonPath("$.groups[0].photos[0].id").value(large));

        call(delete(dismissals + "/" + id), adminToken).andExpect(status().isNoContent());
        call(delete(dismissals + "/" + id), adminToken).andExpect(status().isNotFound());
        call(get("/api/v1/admin/media/similar"), adminToken).andExpect(jsonPath("$.totalGroups").value(1));

        // Nothing left to bring back once one of two is in the trash; purging it takes it out of the dismissal.
        call(post(dismissals), adminToken, both).andExpect(status().isCreated());
        call(delete("/api/v1/media/" + small), adminToken).andExpect(status().isNoContent());
        call(get(dismissals), adminToken).andExpect(jsonPath("$.totalGroups").value(0));
        mediaRepository.deleteById(UUID.fromString(large));
        assertThat(jdbc.queryForObject("select count(*) from similar_dismissal_items", Integer.class)).isEqualTo(1);
    }

    @Test
    void rawFile_isShownThroughItsLargestEmbeddedJpeg() throws Exception {
        ByteArrayOutputStream raw = new ByteArrayOutputStream();
        raw.write(new byte[500]);
        raw.write(picture(9, 160, 120)); // the small thumbnail comes first
        raw.write(new byte[] {(byte) 0xff, (byte) 0xd8, (byte) 0xff, (byte) 0xc4, 1, 2, 3}); // looks like a JPEG, isn't
        raw.write(picture(9, 900, 600));
        raw.write(new byte[5000]);
        // Browsers may call RAW files TIFF; the extension wins.
        String id = upload(aliceToken, "IMG_0001.CR2", "image/tiff", raw.toByteArray());
        worker.drain();

        call(get("/api/v1/media/" + id), aliceToken)
                .andExpect(jsonPath("$.status").value("READY"))
                .andExpect(jsonPath("$.mimeType").value("image/x-canon-cr2"))
                .andExpect(jsonPath("$.width").value(900))
                .andExpect(jsonPath("$.height").value(600))
                .andExpect(jsonPath("$.previewUrl").isString());

        String empty = upload(aliceToken, "empty.nef", "", new byte[2000]);
        worker.drain();
        assertThat(mediaRepository.findById(UUID.fromString(empty)).orElseThrow())
                .satisfies(m -> assertThat(m.getStatus()).isEqualTo(MediaStatus.FAILED))
                .satisfies(m -> assertThat(m.getProcessingError()).contains("no embedded preview"));
    }

    // --- helpers ---

    private void shareWithFamily(String id) throws Exception {
        Number tag = JsonPath.read(call(post("/api/v1/tags"), aliceToken, "{\"name\":\"shared\"}")
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");
        call(put("/api/v1/media/" + id + "/tags"), aliceToken, "{\"tagIds\":[" + tag + "]}")
                .andExpect(status().isOk());
        call(put("/api/v1/admin/tags/" + tag + "/grants"), adminToken, "{\"groupIds\":[" + familyId + "]}")
                .andExpect(status().isOk());
    }

    private String upload(String token, String filename, byte[] bytes) throws Exception {
        return upload(token, filename, "image/jpeg", bytes);
    }

    private String upload(String token, String filename, String mime, byte[] bytes) throws Exception {
        String start = call(post("/api/v1/uploads"), token, startBody(filename, mime, bytes))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(start, "$.mediaId");
        HttpResponse<Void> response = HTTP.send(HttpRequest.newBuilder(URI.create(JsonPath.read(start, "$.parts[0].url")))
                .PUT(HttpRequest.BodyPublishers.ofByteArray(bytes)).build(), HttpResponse.BodyHandlers.discarding());
        assertThat(response.statusCode()).isEqualTo(200);
        String etag = response.headers().firstValue("ETag").orElseThrow().replace("\"", "\\\"");
        call(post("/api/v1/uploads/" + id + "/complete"), token,
                "{\"parts\":[{\"partNumber\":1,\"etag\":\"" + etag + "\"}]}").andExpect(status().isOk());
        return id;
    }

    private static String startBody(String filename, byte[] bytes) throws Exception {
        return startBody(filename, "image/jpeg", bytes);
    }

    private static String startBody(String filename, String mime, byte[] bytes) throws Exception {
        return "{\"filename\":\"" + filename + "\",\"size\":" + bytes.length + ",\"mimeType\":\"" + mime
                + "\",\"sha256\":\"" + sha256(bytes) + "\"}";
    }

    private Media saveReady(User owner, Instant takenAt) throws Exception {
        UUID id = UUID.randomUUID();
        return mediaRepository.save(Media.builder()
                .id(id).owner(owner).type(com.narvalo.photoservice.entity.MediaType.PHOTO)
                .status(MediaStatus.READY).sha256(sha256(id.toString().getBytes())).sizeBytes(1)
                .mimeType("image/jpeg").originalFilename(id + ".jpg").originalKey("originals/test/" + id + ".jpg")
                .takenAt(takenAt).takenAtSource(TakenAtSource.EXIF).createdAt(takenAt).updatedAt(takenAt)
                .build());
    }

    /** A picture of coloured blocks: the same seed gives the same motif at any size. */
    private static byte[] picture(long seed, int width, int height) throws Exception {
        Random random = new Random(seed);
        BufferedImage motif = new BufferedImage(1800, 1200, BufferedImage.TYPE_INT_RGB);
        Graphics2D m = motif.createGraphics();
        for (int y = 0; y < 8; y++) {
            for (int x = 0; x < 12; x++) {
                m.setColor(new Color(random.nextInt(0x1000000)));
                m.fillRect(x * 150, y * 150, 150, 150);
            }
        }
        m.dispose();
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(motif, 0, 0, width, height, null);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "jpg", out);
        return out.toByteArray();
    }

    private static String sha256(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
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
