package com.narvalo.photoservice.scanning;

import com.jayway.jsonpath.JsonPath;
import com.narvalo.photoservice.IntegrationTest;
import com.narvalo.photoservice.entity.Media;
import com.narvalo.photoservice.entity.MediaStatus;
import com.narvalo.photoservice.entity.MediaType;
import com.narvalo.photoservice.entity.TakenAtSource;
import com.narvalo.photoservice.entity.User;
import com.narvalo.photoservice.entity.UserRole;
import com.narvalo.photoservice.processing.ProcessingProperties;
import com.narvalo.photoservice.processing.ProcessingWorker;
import com.narvalo.photoservice.processing.TestVideos;
import com.narvalo.photoservice.repository.MediaRepository;
import com.narvalo.photoservice.repository.UserRepository;
import com.narvalo.photoservice.security.TestDatabase;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.startsWith;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@IntegrationTest
class ScanIntegrationTest {

    private static final String PASSWORD = "integration-password";
    private static final HttpClient HTTP = HttpClient.newHttpClient();
    private static final String SOURCE_BUCKET = "backfill-source";

    @Autowired private WebApplicationContext context;
    @Autowired private UserRepository userRepository;
    @Autowired private MediaRepository mediaRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private ProcessingWorker worker;
    @Autowired private ScanWalker walker;
    @Autowired private ProcessingProperties properties;
    @Autowired private S3Client s3;
    @Autowired private com.narvalo.photoservice.storage.StorageProperties storageProperties;
    @Autowired private com.narvalo.photoservice.processing.JobService jobService;
    @Autowired private com.narvalo.photoservice.processing.VideoTools videoTools;
    @Autowired private com.narvalo.photoservice.repository.MediaDerivativeRepository derivativeRepository;

    private MockMvc mockMvc;
    private User alice;
    private String adminToken;
    private String aliceToken;
    private Path root;

    @BeforeEach
    void setUp() throws Exception {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        TestDatabase.clear(context);
        saveUser("admin@example.com", "Admin", UserRole.ADMIN);
        alice = saveUser("alice@example.com", "Alice", UserRole.USER);
        adminToken = login("admin@example.com");
        aliceToken = login("alice@example.com");
        root = properties.importRoot();
        deleteRecursively(root);
        Files.createDirectories(root);
    }

    @AfterEach
    void tearDown() throws Exception {
        deleteRecursively(root);
    }

    @Test
    void localScan_classifiesImportsAndRescansAsInLibrary() throws Exception {
        byte[] sunset = jpeg(900, 600, Color.ORANGE);
        byte[] forest = jpeg(640, 480, Color.GREEN);
        byte[] known = jpeg(300, 200, Color.RED);
        Path album = Files.createDirectories(root.resolve("photos/2019"));
        write(album.resolve("sunset.jpg"), sunset, Instant.parse("2019-08-01T19:30:00Z"));
        write(album.resolve("forest.JPG"), forest, Instant.parse("2019-08-02T09:00:00Z"));
        Path copies = Files.createDirectories(root.resolve("photos/backup"));
        write(copies.resolve("sunset copy.jpg"), sunset, Instant.parse("2020-01-01T00:00:00Z"));
        write(album.resolve("known.jpg"), known, null);
        Files.writeString(album.resolve("notes.txt"), "not a photo");
        Files.writeString(album.resolve(".DS_Store"), "hidden");
        Files.createDirectories(root.resolve("photos/@eaDir"));
        Files.write(root.resolve("photos/@eaDir/thumb.jpg"), jpeg(10, 10, Color.BLACK));
        Media inLibrary = saveReadyMedia(alice, known);

        long scanId = startScan("{\"source\":\"LOCAL\",\"root\":\"photos\",\"targetOwnerId\":" + alice.getId() + "}");
        walker.await(scanId);

        call(get("/api/v1/admin/scans/" + scanId), adminToken)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.root").value(root.resolve("photos").toAbsolutePath().normalize().toString()))
                .andExpect(jsonPath("$.targetOwner.displayName").value("Alice"))
                .andExpect(jsonPath("$.filesFound").value(5))
                .andExpect(jsonPath("$.filesProcessed").value(5))
                .andExpect(jsonPath("$.classifications.NEW").value(2))
                .andExpect(jsonPath("$.classifications.IN_LIBRARY").value(1))
                .andExpect(jsonPath("$.classifications.DUPLICATE_IN_SCAN").value(1))
                .andExpect(jsonPath("$.classifications.UNSUPPORTED").value(1))
                .andExpect(jsonPath("$.classifications.ERROR").value(0))
                .andExpect(jsonPath("$.newBytes").value(sunset.length + forest.length));

        Map<String, Map<String, Object>> items = items(scanId);
        assertThat(items.keySet()).containsExactlyInAnyOrder("2019/sunset.jpg", "2019/forest.JPG",
                "backup/sunset copy.jpg", "2019/known.jpg", "2019/notes.txt");
        assertThat(items.get("2019/known.jpg").get("matchedMediaId")).isEqualTo(inLibrary.getId().toString());
        // The walk sees 2019/ before backup/, so the copy in backup/ is the duplicate.
        assertThat(items.get("backup/sunset copy.jpg"))
                .containsEntry("classification", "DUPLICATE_IN_SCAN")
                .containsEntry("matchedPath", "2019/sunset.jpg");

        String csv = call(get("/api/v1/admin/scans/" + scanId + "/items.csv?classification=DUPLICATE_IN_SCAN"),
                adminToken)
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition",
                        "attachment; filename=\"scan-" + scanId + "-duplicate_in_scan.csv\""))
                .andReturn().getResponse().getContentAsString();
        assertThat(csv.split("\r\n")).hasSize(2);
        assertThat(csv).contains("backup/sunset copy.jpg,").contains(",2019/sunset.jpg,");

        call(post("/api/v1/admin/scans/" + scanId + "/import"), adminToken, "{\"all\":true}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.queued").value(2))
                .andExpect(jsonPath("$.skipped").value(0));
        call(get("/api/v1/admin/scans/" + scanId), adminToken)
                .andExpect(jsonPath("$.imports.queued").value(2));
        // Already queued: nothing new to do.
        call(post("/api/v1/admin/scans/" + scanId + "/import"), adminToken, "{\"all\":true}")
                .andExpect(jsonPath("$.queued").value(0));
        call(delete("/api/v1/admin/scans/" + scanId), adminToken)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Wait until this scan's imports have finished"));

        assertThat(worker.drain()).isEqualTo(2);

        call(get("/api/v1/admin/scans/" + scanId), adminToken)
                .andExpect(jsonPath("$.imports.queued").value(0))
                .andExpect(jsonPath("$.imports.imported").value(2));
        String sunsetId = (String) items(scanId).get("2019/sunset.jpg").get("importedMediaId");
        String detail = call(get("/api/v1/media/" + sunsetId), aliceToken)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("READY"))
                .andExpect(jsonPath("$.owner.displayName").value("Alice"))
                .andExpect(jsonPath("$.originalFilename").value("sunset.jpg"))
                .andExpect(jsonPath("$.width").value(900))
                .andExpect(jsonPath("$.takenAt").value("2019-08-01T19:30:00Z"))
                .andExpect(jsonPath("$.takenAtSource").value("FILE_MTIME"))
                .andReturn().getResponse().getContentAsString();
        assertThat(fetch(JsonPath.read(detail, "$.originalUrl")).body()).isEqualTo(sunset);
        // The source folder is untouched.
        assertThat(Files.readAllBytes(album.resolve("sunset.jpg"))).isEqualTo(sunset);

        // A second scan (absolute path this time) finds everything supported in the library now.
        String absolute = root.resolve("photos").toString().replace("\\", "\\\\");
        long rescan = startScan("{\"source\":\"LOCAL\",\"root\":\"" + absolute + "\",\"targetOwnerId\":"
                + alice.getId() + "}");
        walker.await(rescan);
        call(get("/api/v1/admin/scans/" + rescan), adminToken)
                .andExpect(jsonPath("$.classifications.NEW").value(0))
                .andExpect(jsonPath("$.classifications.IN_LIBRARY").value(4))
                .andExpect(jsonPath("$.classifications.UNSUPPORTED").value(1));

        // A match in the trash is flagged: deleting the source copy could lose the last one.
        assertThat(items(rescan).get("2019/sunset.jpg")).containsEntry("matchedInTrash", false);
        String matched = (String) items(rescan).get("2019/sunset.jpg").get("matchedMediaId");
        call(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete("/api/v1/media/" + matched),
                adminToken).andExpect(status().isNoContent());
        assertThat(items(rescan).get("2019/sunset.jpg")).containsEntry("matchedInTrash", true);

        call(delete("/api/v1/admin/scans/" + scanId), adminToken).andExpect(status().isNoContent());
        call(get("/api/v1/admin/scans"), adminToken).andExpect(jsonPath("$", hasSize(1)));
    }

    @Test
    void localScan_staysInsideTheImportFolder() throws Exception {
        Files.createDirectories(root.resolve("a/b"));
        String outside = root.getParent().toString().replace("\\", "\\\\");
        call(post("/api/v1/admin/scans"), adminToken,
                "{\"source\":\"LOCAL\",\"root\":\"../\",\"targetOwnerId\":" + alice.getId() + "}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(startsWith("Scans can only read below")));
        call(post("/api/v1/admin/scans"), adminToken,
                "{\"source\":\"LOCAL\",\"root\":\"" + outside + "\",\"targetOwnerId\":" + alice.getId() + "}")
                .andExpect(status().isBadRequest());
        call(post("/api/v1/admin/scans"), adminToken,
                "{\"source\":\"LOCAL\",\"root\":\"missing\",\"targetOwnerId\":" + alice.getId() + "}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(startsWith("Folder not found")));
        call(post("/api/v1/admin/scans"), adminToken, "{\"source\":\"LOCAL\",\"targetOwnerId\":999999}")
                .andExpect(status().isNotFound());

        call(get("/api/v1/admin/scans/folders"), adminToken)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.path").value(""))
                .andExpect(jsonPath("$.parent").doesNotExist())
                .andExpect(jsonPath("$.folders[0]").value("a"));
        call(get("/api/v1/admin/scans/folders?path=a"), adminToken)
                .andExpect(jsonPath("$.path").value("a"))
                .andExpect(jsonPath("$.parent").value(""))
                .andExpect(jsonPath("$.folders[0]").value("b"));
        call(get("/api/v1/admin/scans/folders?path=../.."), adminToken).andExpect(status().isBadRequest());

        // Admins only.
        call(get("/api/v1/admin/scans"), aliceToken).andExpect(status().isForbidden());
    }

    @Test
    void browserScan_importsByUploadingForTheOwner() throws Exception {
        byte[] lake = jpeg(800, 500, Color.CYAN);
        byte[] known = jpeg(200, 100, Color.MAGENTA);
        saveReadyMedia(alice, known);

        long scanId = startScan("{\"source\":\"BROWSER\",\"root\":\"Pictures\",\"targetOwnerId\":"
                + alice.getId() + "}");
        call(get("/api/v1/admin/scans/" + scanId), adminToken)
                .andExpect(jsonPath("$.status").value("RUNNING"))
                .andExpect(jsonPath("$.root").value("Pictures"));
        call(post("/api/v1/admin/scans/" + scanId + "/items"), adminToken, "{\"items\":["
                + item("2020/lake.jpg", lake) + "," + item("2020/known.jpg", known) + ","
                + item("copies/lake.jpg", lake) + ","
                + "{\"path\":\"2020/readme.pdf\",\"size\":10},"
                + "{\"path\":\"2020/locked.jpg\",\"size\":10,\"error\":\"Permission denied\"}]}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.filesFound").value(5))
                .andExpect(jsonPath("$.classifications.NEW").value(1))
                .andExpect(jsonPath("$.classifications.IN_LIBRARY").value(1))
                .andExpect(jsonPath("$.classifications.DUPLICATE_IN_SCAN").value(1))
                .andExpect(jsonPath("$.classifications.UNSUPPORTED").value(1))
                .andExpect(jsonPath("$.classifications.ERROR").value(1));
        call(post("/api/v1/admin/scans/" + scanId + "/finish"), adminToken)
                .andExpect(jsonPath("$.status").value("COMPLETED"));
        call(post("/api/v1/admin/scans/" + scanId + "/items"), adminToken,
                "{\"items\":[" + item("x.jpg", lake) + "]}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("This scan has already finished"));
        call(post("/api/v1/admin/scans/" + scanId + "/import"), adminToken, "{\"all\":true}")
                .andExpect(status().isBadRequest());

        Map<String, Map<String, Object>> items = items(scanId);
        assertThat(items.get("2020/locked.jpg")).containsEntry("error", "Permission denied");
        Number lakeItem = (Number) items.get("2020/lake.jpg").get("id");
        Number dupItem = (Number) items.get("copies/lake.jpg").get("id");
        call(post("/api/v1/admin/scans/" + scanId + "/items/" + dupItem + "/upload"), adminToken)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Only new files are imported"));

        String start = call(post("/api/v1/admin/scans/" + scanId + "/items/" + lakeItem + "/upload"), adminToken)
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String mediaId = JsonPath.read(start, "$.mediaId");
        call(get("/api/v1/admin/scans/" + scanId), adminToken)
                .andExpect(jsonPath("$.imports.queued").value(1))
                .andExpect(jsonPath("$.imports.uploading").value(1));
        String etag = putPart(JsonPath.read(start, "$.parts[0].url"), lake);
        // Alice will own it, but the admin uploading it completes it.
        call(post("/api/v1/uploads/" + mediaId + "/complete"), adminToken,
                "{\"parts\":[{\"partNumber\":1,\"etag\":" + etag + "}]}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.owner.displayName").value("Alice"))
                .andExpect(jsonPath("$.originalFilename").value("lake.jpg"));
        // Uploaded, waiting for processing.
        call(get("/api/v1/admin/scans/" + scanId), adminToken)
                .andExpect(jsonPath("$.imports.queued").value(1))
                .andExpect(jsonPath("$.imports.uploading").value(0));
        assertThat(worker.drain()).isEqualTo(1);
        call(get("/api/v1/admin/scans/" + scanId), adminToken)
                .andExpect(jsonPath("$.imports.imported").value(1))
                .andExpect(jsonPath("$.imports.withoutPreview").value(0));

        assertThat(items(scanId).get("2020/lake.jpg"))
                .containsEntry("importStatus", "IMPORTED")
                .containsEntry("importedMediaId", mediaId);
        call(get("/api/v1/media/" + mediaId), aliceToken)
                .andExpect(jsonPath("$.status").value("READY"))
                .andExpect(jsonPath("$.mine").value(true));
        call(post("/api/v1/admin/scans/" + scanId + "/items/" + lakeItem + "/upload"), adminToken)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("This file has already been imported"));
    }

    @Test
    void browserScan_abortedUploadCanBeRetried() throws Exception {
        byte[] lake = jpeg(400, 300, Color.PINK);
        long scanId = startScan("{\"source\":\"BROWSER\",\"targetOwnerId\":" + alice.getId() + "}");
        call(post("/api/v1/admin/scans/" + scanId + "/items"), adminToken,
                "{\"items\":[" + item("lake.jpg", lake) + "]}")
                .andExpect(status().isOk());
        Number itemId = (Number) items(scanId).get("lake.jpg").get("id");
        String upload = "/api/v1/admin/scans/" + scanId + "/items/" + itemId + "/upload";
        String mediaId = JsonPath.read(call(post(upload), adminToken).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.mediaId");

        // The future owner may abandon it too.
        call(delete("/api/v1/uploads/" + mediaId), aliceToken).andExpect(status().isNoContent());
        assertThat(items(scanId).get("lake.jpg")).containsEntry("importStatus", "NONE");

        // Starting again while an attempt is unfinished replaces it.
        call(post(upload), adminToken).andExpect(status().isCreated());
        call(post(upload), adminToken).andExpect(status().isCreated());
        assertThat(mediaRepository.count()).isEqualTo(1);
        String current = (String) items(scanId).get("lake.jpg").get("importedMediaId");
        call(delete("/api/v1/uploads/" + current), adminToken).andExpect(status().isNoContent());
        assertThat(mediaRepository.count()).isZero();
    }

    @Test
    void s3Scan_copiesNewObjectsServerSide() throws Exception {
        if (s3.listBuckets().buckets().stream().noneMatch(b -> b.name().equals(SOURCE_BUCKET))) {
            s3.createBucket(b -> b.bucket(SOURCE_BUCKET));
        }
        s3.listObjectsV2Paginator(b -> b.bucket(SOURCE_BUCKET)).contents()
                .forEach(o -> s3.deleteObject(b -> b.bucket(SOURCE_BUCKET).key(o.key())));
        byte[] dunes = jpeg(700, 400, Color.YELLOW);
        s3.putObject(b -> b.bucket(SOURCE_BUCKET).key("old-phone/DCIM/dunes.jpg"), RequestBody.fromBytes(dunes));
        s3.putObject(b -> b.bucket(SOURCE_BUCKET).key("old-phone/DCIM/"), RequestBody.empty());
        s3.putObject(b -> b.bucket(SOURCE_BUCKET).key("old-phone/list.csv"), RequestBody.fromString("a,b"));
        s3.putObject(b -> b.bucket(SOURCE_BUCKET).key("elsewhere/dunes.jpg"), RequestBody.fromBytes(dunes));

        call(post("/api/v1/admin/scans"), adminToken,
                "{\"source\":\"S3\",\"bucket\":\"photos-test\",\"prefix\":\"originals/\",\"targetOwnerId\":"
                        + alice.getId() + "}")
                .andExpect(status().isBadRequest());
        long scanId = startScan("{\"source\":\"S3\",\"bucket\":\"" + SOURCE_BUCKET
                + "\",\"prefix\":\"old-phone/\",\"targetOwnerId\":" + alice.getId() + "}");
        walker.await(scanId);
        call(get("/api/v1/admin/scans/" + scanId), adminToken)
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.root").value("s3://" + SOURCE_BUCKET + "/old-phone/"))
                .andExpect(jsonPath("$.filesFound").value(2))
                .andExpect(jsonPath("$.classifications.NEW").value(1))
                .andExpect(jsonPath("$.classifications.UNSUPPORTED").value(1));

        Number itemId = (Number) items(scanId).get("old-phone/DCIM/dunes.jpg").get("id");
        call(post("/api/v1/admin/scans/" + scanId + "/import"), adminToken, "{\"itemIds\":[" + itemId + "]}")
                .andExpect(jsonPath("$.queued").value(1));
        assertThat(worker.drain()).isEqualTo(1);
        Media media = mediaRepository.findAll().getFirst();
        assertThat(media.getStatus()).isEqualTo(MediaStatus.READY);
        assertThat(media.getOriginalFilename()).isEqualTo("dunes.jpg");
        assertThat(media.getOriginalKey()).startsWith("originals/");
        // The source object stays.
        assertThat(s3.getObjectAsBytes(b -> b.bucket(SOURCE_BUCKET).key("old-phone/DCIM/dunes.jpg")).asByteArray())
                .isEqualTo(dunes);
    }

    @Test
    void s3Scan_datesFilesByTagThenFolderThenStorageTime() throws Exception {
        if (s3.listBuckets().buckets().stream().noneMatch(b -> b.name().equals(SOURCE_BUCKET))) {
            s3.createBucket(b -> b.bucket(SOURCE_BUCKET));
        }
        s3.listObjectsV2Paginator(b -> b.bucket(SOURCE_BUCKET)).contents()
                .forEach(o -> s3.deleteObject(b -> b.bucket(SOURCE_BUCKET).key(o.key())));
        String tagged = "dated/year=2018/month=12/day=26/tagged.jpg";
        String foldered = "dated/year=2019/month=03/day=14/folder.jpg";
        String plain = "dated/misc/plain.jpg";
        s3.putObject(b -> b.bucket(SOURCE_BUCKET).key(tagged).tagging(software.amazon.awssdk.services.s3.model.Tagging
                        .builder().tagSet(software.amazon.awssdk.services.s3.model.Tag.builder()
                                .key("modification_time").value("2018-12-25 07:10:43").build()).build()),
                RequestBody.fromBytes(jpeg(300, 200, Color.RED)));
        s3.putObject(b -> b.bucket(SOURCE_BUCKET).key(foldered), RequestBody.fromBytes(jpeg(300, 200, Color.GREEN)));
        s3.putObject(b -> b.bucket(SOURCE_BUCKET).key(plain), RequestBody.fromBytes(jpeg(300, 200, Color.BLUE)));
        java.time.ZoneId zone = properties.defaultZone();
        Instant savedTime = java.time.LocalDateTime.parse("2018-12-25T07:10:43").atZone(zone).toInstant();
        Instant folderDay = java.time.LocalDateTime.parse("2019-03-14T12:00:00").atZone(zone).toInstant();

        long scanId = startScan("{\"source\":\"S3\",\"bucket\":\"" + SOURCE_BUCKET
                + "\",\"prefix\":\"dated/\",\"targetOwnerId\":" + alice.getId() + "}");
        walker.await(scanId);
        Map<String, Map<String, Object>> items = items(scanId);
        assertThat(items.get(tagged)).containsEntry("takenAt", savedTime.toString())
                .containsEntry("takenAtSource", "MTIME_TAG");
        assertThat(items.get(foldered)).containsEntry("takenAt", folderDay.toString())
                .containsEntry("takenAtSource", "FOLDER");
        assertThat(items.get(plain)).containsEntry("takenAt", items.get(plain).get("lastModified"))
                .containsEntry("takenAtSource", "STORED");
        String csv = call(get("/api/v1/admin/scans/" + scanId + "/items.csv"), adminToken)
                .andReturn().getResponse().getContentAsString();
        call(get("/api/v1/admin/scans/" + scanId), adminToken).andExpect(jsonPath("$.reading").doesNotExist());
        assertThat(csv).contains(",taken_at,taken_at_source,latitude,longitude,description\r\n")
                .contains(savedTime + ",MTIME_TAG,,,\r\n");

        call(post("/api/v1/admin/scans/" + scanId + "/import"), adminToken, "{\"all\":true}")
                .andExpect(jsonPath("$.queued").value(3));
        assertThat(worker.drain()).isEqualTo(3);
        Map<String, Media> media = mediaRepository.findAll().stream()
                .collect(Collectors.toMap(Media::getOriginalFilename, m -> m));
        assertThat(media.get("tagged.jpg").getTakenAt()).isEqualTo(savedTime);
        assertThat(media.get("tagged.jpg").getTakenAtSource()).isEqualTo(TakenAtSource.FILE_MTIME);
        // The copy leaves the source's tags behind (copying them would need s3:PutObjectTagging).
        assertThat(s3.getObjectTagging(b -> b.bucket(storageProperties.bucket())
                .key(media.get("tagged.jpg").getOriginalKey())).tagSet()).isEmpty();
        assertThat(media.get("folder.jpg").getTakenAt()).isEqualTo(folderDay);
        assertThat(media.get("folder.jpg").getTakenAtSource()).isEqualTo(TakenAtSource.FOLDER);
        assertThat(media.get("plain.jpg").getTakenAtSource()).isEqualTo(TakenAtSource.FILE_MTIME);
        call(get("/api/v1/media/" + media.get("folder.jpg").getId()), aliceToken)
                .andExpect(jsonPath("$.takenAtSource").value("FOLDER"));
    }

    @Test
    void localImport_ofAChangedFileFails() throws Exception {
        Path file = root.resolve("pic.jpg");
        write(file, jpeg(500, 400, Color.BLUE), null);
        long scanId = startScan("{\"source\":\"LOCAL\",\"targetOwnerId\":" + alice.getId() + "}");
        walker.await(scanId);
        call(post("/api/v1/admin/scans/" + scanId + "/import"), adminToken, "{\"all\":true}")
                .andExpect(jsonPath("$.queued").value(1));
        Files.write(file, jpeg(510, 400, Color.BLUE)); // edited after the scan

        assertThat(worker.drain()).isEqualTo(1);
        assertThat(items(scanId).get("pic.jpg"))
                .containsEntry("importStatus", "FAILED")
                .containsEntry("error", "The file changed since it was scanned; scan again");
        assertThat(mediaRepository.count()).isZero();
    }

    @Test
    void videoImport_getsPosterPlaybackAndHoverClip() throws Exception {
        assumeTrue(TestVideos.ffmpegAvailable(), "ffmpeg is not installed");
        TestVideos.make(root.resolve("clip.mov"), TestVideos.hevc(), "creation_time=2021-05-06T07:08:09Z");
        TestVideos.make(root.resolve("clip.mp4"), TestVideos.h264());
        long scanId = startScan("{\"source\":\"LOCAL\",\"targetOwnerId\":" + alice.getId() + "}");
        walker.await(scanId);
        call(post("/api/v1/admin/scans/" + scanId + "/import"), adminToken, "{\"all\":true}")
                .andExpect(jsonPath("$.queued").value(2));
        assertThat(worker.drain()).isEqualTo(2);

        Map<String, Map<String, Object>> items = items(scanId);
        String hevcId = (String) items.get("clip.mov").get("importedMediaId");
        String h264Id = (String) items.get("clip.mp4").get("importedMediaId");
        String hevc = call(get("/api/v1/media/" + hevcId), aliceToken)
                .andExpect(jsonPath("$.status").value("READY"))
                .andExpect(jsonPath("$.type").value("VIDEO"))
                .andExpect(jsonPath("$.width").value(320))
                .andExpect(jsonPath("$.height").value(240))
                .andExpect(jsonPath("$.videoCodec").value("hevc"))
                .andExpect(jsonPath("$.audioCodec").value("aac"))
                .andExpect(jsonPath("$.takenAt").value("2021-05-06T07:08:09Z"))
                .andExpect(jsonPath("$.takenAtSource").value("EXIF"))
                .andReturn().getResponse().getContentAsString();
        Number duration = JsonPath.read(hevc, "$.durationMs");
        assertThat(duration.longValue()).isBetween(1900L, 2200L);
        String playback = JsonPath.read(hevc, "$.playbackUrl");
        assertThat(playback).contains("/derivatives/" + hevcId + "/playback.mp4");
        assertThat(fetch(playback).headers().firstValue("Content-Type")).hasValue("video/mp4");
        assertThat(fetch(JsonPath.read(hevc, "$.thumbUrl")).statusCode()).isEqualTo(200);

        // Browser-safe H.264 plays from the original; no copy is made.
        String h264 = call(get("/api/v1/media/" + h264Id), aliceToken)
                .andExpect(jsonPath("$.videoCodec").value("h264"))
                .andReturn().getResponse().getContentAsString();
        assertThat((String) JsonPath.read(h264, "$.playbackUrl")).contains("/originals/");
        String list = call(get("/api/v1/media?type=VIDEO"), aliceToken)
                .andExpect(jsonPath("$.items", hasSize(2)))
                .andReturn().getResponse().getContentAsString();
        // Both get a hover clip: small, silent, short side 240 px.
        List<String> clips = JsonPath.read(list, "$.items[*].clipUrl");
        assertThat(clips).allSatisfy(url -> assertThat(url).contains("/clip.mp4"));
        var clip = fetch(clips.getFirst());
        assertThat(clip.headers().firstValue("Content-Type")).hasValue("video/mp4");
        assertThat(clip.body().length).isBetween(1, 300_000);
        Path clipFile = Files.write(root.resolveSibling("clip-check.mp4"), clip.body());
        var info = videoTools.probe(clipFile);
        assertThat(info.height()).isEqualTo(240);
        assertThat(info.audioCodec()).isNull();

        // Videos from before hover clips get one at startup, without touching anything else about them.
        UUID older = UUID.fromString(h264Id);
        derivativeRepository.findByMediaId(older).stream()
                .filter(d -> d.getKind() == com.narvalo.photoservice.entity.DerivativeKind.CLIP)
                .forEach(derivativeRepository::delete);
        int before = derivativeRepository.findByMediaId(older).size();
        assertThat(jobService.queueMissingClips()).isEqualTo(1);
        assertThat(jobService.queueMissingClips()).isZero(); // already queued
        assertThat(mediaRepository.findById(older).orElseThrow().getStatus()).isEqualTo(MediaStatus.READY);
        assertThat(worker.drain()).isEqualTo(1);
        assertThat(derivativeRepository.findByMediaId(older)).hasSize(before + 1);
        call(get("/api/v1/media/" + h264Id), aliceToken).andExpect(jsonPath("$.status").value("READY"));
        assertThat(jobService.queueMissingClips()).isZero();
    }

    @Test
    void localScan_readsAGoogleTakeout() throws Exception {
        // One export in two parts, unpacked beside each other: the JSON files are in the other one.
        Path photos = Files.createDirectories(root.resolve("part1/Takeout/Google Photos/Photos from 2015"));
        Path json = Files.createDirectories(root.resolve("part2/Takeout/Google Photos/Photos from 2015"));
        Instant unpacked = Instant.parse("2026-12-01T10:00:00Z");
        write(photos.resolve("beach.jpg"), jpeg(500, 400, Color.BLUE), unpacked);
        write(photos.resolve("beach(1).jpg"), jpeg(500, 401, Color.BLUE), unpacked);
        write(photos.resolve("beach-edited.jpg"), jpeg(500, 402, Color.BLUE), unpacked);
        write(photos.resolve("alone.jpg"), jpeg(500, 403, Color.BLUE), unpacked);
        write(photos.resolve("binned.jpg"), jpeg(500, 404, Color.BLUE), unpacked);
        write(photos.resolve("private.jpg"), jpeg(500, 405, Color.BLUE), unpacked);
        Files.writeString(json.resolve("beach.jpg.supplemental-metadata.json"),
                takeout("2015-07-04T12:00:00Z", 52.1, 4.3, "Mum &amp; dad", ""));
        Files.writeString(json.resolve("beach.jpg.supplemental-metadata(1).json"),
                takeout("2015-07-05T12:00:00Z", 0, 0, "", ""));
        Files.writeString(json.resolve("binned.jpg.json"),
                takeout("2015-07-06T12:00:00Z", 0, 0, "", ",\"trashed\":true"));
        Files.writeString(json.resolve("private.jpg.supplemental-me.json"),
                takeout("2015-07-07T12:00:00Z", 0, 0, "", ",\"inLockedFolder\":true"));
        Files.writeString(json.resolve("metadata.json"), "{\"title\":\"Summer\",\"date\":{\"timestamp\":\"1\"}}");

        long scanId = startScan("{\"source\":\"LOCAL\",\"targetOwnerId\":" + alice.getId() + "}");
        walker.await(scanId);
        call(get("/api/v1/admin/scans/" + scanId), adminToken)
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.filesFound").value(7)) // the album's own JSON is just an unsupported file
                .andExpect(jsonPath("$.filesProcessed").value(7))
                .andExpect(jsonPath("$.classifications.NEW").value(5))
                .andExpect(jsonPath("$.classifications.TRASHED").value(1))
                .andExpect(jsonPath("$.classifications.UNSUPPORTED").value(1));
        String folder = "part1/Takeout/Google Photos/Photos from 2015/";
        Map<String, Map<String, Object>> items = items(scanId);
        assertThat(items.get(folder + "beach.jpg")).containsEntry("takenAt", "2015-07-04T12:00:00Z")
                .containsEntry("takenAtSource", "TAKEOUT").containsEntry("latitude", 52.1)
                .containsEntry("description", "Mum & dad");
        assertThat(items.get(folder + "beach(1).jpg")).containsEntry("takenAt", "2015-07-05T12:00:00Z")
                .containsEntry("latitude", null);
        assertThat(items.get(folder + "beach-edited.jpg")).containsEntry("takenAt", "2015-07-04T12:00:00Z");
        assertThat(items.get(folder + "alone.jpg")).containsEntry("takenAt", "2015-01-01T12:00:00Z")
                .containsEntry("takenAtSource", "FOLDER"); // Google's year, not when it was unpacked
        assertThat(items.get(folder + "private.jpg")).containsEntry("sensitive", true);

        call(post("/api/v1/admin/scans/" + scanId + "/import"), adminToken, "{\"all\":true}")
                .andExpect(jsonPath("$.queued").value(5)); // not the one from the trash
        assertThat(worker.drain()).isEqualTo(5);
        Map<String, Media> imported = mediaRepository.findAll().stream()
                .collect(Collectors.toMap(Media::getOriginalFilename, m -> m));
        Media beach = imported.get("beach.jpg");
        assertThat(beach.getStatus()).isEqualTo(MediaStatus.READY);
        assertThat(beach.getTakenAt()).isEqualTo(Instant.parse("2015-07-04T12:00:00Z"));
        assertThat(beach.getTakenAtSource()).isEqualTo(TakenAtSource.TAKEOUT);
        assertThat(beach.getLatitude()).isEqualTo(52.1);
        assertThat(beach.getLongitude()).isEqualTo(4.3);
        assertThat(beach.getDescription()).isEqualTo("Mum & dad");
        assertThat(imported.get("private.jpg").isSensitive()).isTrue();
        assertThat(imported.get("beach.jpg").isSensitive()).isFalse();
    }

    @Test
    void takeoutDate_winsOnlyWhenItWasCorrected() throws Exception {
        byte[] scanned = dated(jpeg(300, 200, Color.GRAY), "2020:05:05 10:00:00");
        byte[] camera = dated(jpeg(300, 201, Color.GRAY), "2015:07:04 14:00:00");
        write(root.resolve("print.jpg"), scanned, null);
        write(root.resolve("camera.jpg"), camera, null);
        Files.writeString(root.resolve("print.jpg.json"), takeout("1984-06-01T12:00:00Z", 0, 0, "", ""));
        Files.writeString(root.resolve("camera.jpg.json"), takeout("2015-07-04T12:00:00Z", 1.5, 2.5, "", ""));
        long scanId = startScan("{\"source\":\"LOCAL\",\"targetOwnerId\":" + alice.getId() + "}");
        walker.await(scanId);
        call(post("/api/v1/admin/scans/" + scanId + "/import"), adminToken, "{\"all\":true}")
                .andExpect(jsonPath("$.queued").value(2));
        assertThat(worker.drain()).isEqualTo(2);
        Map<String, Media> imported = mediaRepository.findAll().stream()
                .collect(Collectors.toMap(Media::getOriginalFilename, m -> m));
        assertThat(imported.get("print.jpg").getTakenAt()).isEqualTo(Instant.parse("1984-06-01T12:00:00Z"));
        assertThat(imported.get("print.jpg").getTakenAtSource()).isEqualTo(TakenAtSource.TAKEOUT);
        assertThat(imported.get("camera.jpg").getTakenAtSource()).isEqualTo(TakenAtSource.EXIF);
        assertThat(imported.get("camera.jpg").getLatitude()).isEqualTo(1.5); // the file has none
    }

    @Test
    void browserScan_readsAGoogleTakeout() throws Exception {
        byte[] lake = jpeg(700, 500, Color.CYAN);
        long scanId = startScan("{\"source\":\"BROWSER\",\"targetOwnerId\":" + alice.getId() + "}");
        String sidecars = "/api/v1/admin/scans/" + scanId + "/sidecars";
        String content = takeout("2015-07-04T12:00:00Z", 52.1, 4.3, "Lake", "").replace("\n", "")
                .replace("\"", "\\\"");
        call(post(sidecars), adminToken, "{\"files\":[{\"path\":\"2015/lake.jpg.json\",\"content\":\"" + content
                + "\"},{\"path\":\"2015/other.json\",\"content\":\"not json\"}]}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accepted", hasSize(1)))
                .andExpect(jsonPath("$.accepted[0]").value("2015/lake.jpg.json"));
        call(post("/api/v1/admin/scans/" + scanId + "/items"), adminToken,
                "{\"items\":[" + item("2015/lake.jpg", lake) + "]}").andExpect(status().isOk());
        call(post(sidecars), adminToken, "{\"files\":[{\"path\":\"a.json\",\"content\":\"{}\"}]}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Send the JSON files before the photos"));
        call(post(sidecars), aliceToken, "{\"files\":[]}").andExpect(status().isForbidden());
        call(post("/api/v1/admin/scans/" + scanId + "/finish"), adminToken).andExpect(status().isOk());

        Number itemId = (Number) items(scanId).get("2015/lake.jpg").get("id");
        String mediaId = JsonPath.read(call(
                post("/api/v1/admin/scans/" + scanId + "/items/" + itemId + "/upload"), adminToken)
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.mediaId");
        Media media = mediaRepository.findById(UUID.fromString(mediaId)).orElseThrow();
        assertThat(media.getTakenAt()).isEqualTo(Instant.parse("2015-07-04T12:00:00Z"));
        assertThat(media.getTakenAtSource()).isEqualTo(TakenAtSource.TAKEOUT);
        assertThat(media.getLatitude()).isEqualTo(52.1);
        assertThat(media.getDescription()).isEqualTo("Lake");
    }

    // --- helpers ---

    /** A Takeout JSON file; `more` goes at the end of the object. */
    private static String takeout(String takenAt, double latitude, double longitude, String description,
            String more) {
        return """
                {"title":"x.jpg","description":"%s","photoTakenTime":{"timestamp":"%d","formatted":"x"},
                 "geoData":{"latitude":%s,"longitude":%s,"altitude":0.0}%s}
                """.formatted(description, Instant.parse(takenAt).getEpochSecond(), latitude, longitude, more);
    }

    /** The JPEG with an EXIF block that only has DateTime. */
    private static byte[] dated(byte[] jpeg, String date) {
        byte[] tiff = java.nio.ByteBuffer.allocate(46).put("Exif\0\0".getBytes()).put("MM".getBytes()).putShort((short) 42)
                .putInt(8).putShort((short) 1).putShort((short) 0x132).putShort((short) 2).putInt(20).putInt(26)
                .putInt(0).array();
        java.nio.ByteBuffer out = java.nio.ByteBuffer.allocate(jpeg.length + 4 + 32 + 20);
        out.put(jpeg, 0, 2).putShort((short) 0xFFE1).putShort((short) (2 + 32 + 20)).put(tiff, 0, 32)
                .put((date + "\0").getBytes()).put(jpeg, 2, jpeg.length - 2);
        return out.array();
    }

    private long startScan(String json) throws Exception {
        Number id = JsonPath.read(call(post("/api/v1/admin/scans"), adminToken, json)
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.id");
        return id.longValue();
    }

    /** All items of a scan by path. */
    private Map<String, Map<String, Object>> items(long scanId) throws Exception {
        String body = call(get("/api/v1/admin/scans/" + scanId + "/items?size=500"), adminToken)
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        List<Map<String, Object>> items = JsonPath.read(body, "$.items");
        return items.stream().collect(Collectors.toMap(i -> (String) i.get("path"), i -> i));
    }

    private static String item(String path, byte[] bytes) {
        return "{\"path\":\"" + path + "\",\"size\":" + bytes.length + ",\"sha256\":\"" + sha256(bytes)
                + "\",\"lastModified\":\"2020-02-02T02:02:02Z\"}";
    }

    private static void write(Path file, byte[] bytes, Instant modified) throws Exception {
        Files.write(file, bytes);
        if (modified != null) {
            Files.setLastModifiedTime(file, FileTime.from(modified));
        }
    }

    private Media saveReadyMedia(User owner, byte[] bytes) {
        UUID id = UUID.randomUUID();
        Instant now = Instant.parse("2024-01-01T00:00:00Z");
        return mediaRepository.save(Media.builder()
                .id(id).owner(owner).type(MediaType.PHOTO).status(MediaStatus.READY).sha256(sha256(bytes))
                .sizeBytes(bytes.length).mimeType("image/jpeg").originalFilename("known.jpg")
                .originalKey("originals/test/" + id + ".jpg").takenAt(now).takenAtSource(TakenAtSource.UPLOAD)
                .createdAt(now).updatedAt(now).build());
    }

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

    private static byte[] jpeg(int width, int height, Color color) throws Exception {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setPaint(new GradientPaint(0, 0, color, width, height, Color.DARK_GRAY));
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

    private static void deleteRecursively(Path dir) throws Exception {
        if (!Files.exists(dir)) {
            return;
        }
        try (Stream<Path> paths = Files.walk(dir)) {
            paths.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        }
    }

    private ResultActions call(MockHttpServletRequestBuilder request, String token) throws Exception {
        return mockMvc.perform(request.header("Authorization", "Bearer " + token));
    }

    private ResultActions call(MockHttpServletRequestBuilder request, String token, String json) throws Exception {
        return mockMvc.perform(request.header("Authorization", "Bearer " + token)
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON).content(json));
    }

    private User saveUser(String email, String name, UserRole role) {
        return userRepository.save(User.builder()
                .email(email).displayName(name).passwordHash(passwordEncoder.encode(PASSWORD))
                .role(role).enabled(true).build());
    }

    private String login(String email) throws Exception {
        String body = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.accessToken");
    }
}
