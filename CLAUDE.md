# Project Rules — Photo Service

Photo album REST API: users and groups (Google sign-in), the photo and video library in S3, tag-based access
control, browser-to-S3 uploads and admin backfill scans (server folder, browser folder, S3 prefix).
Sibling projects: `../photo-database` (PostgreSQL runtime + full-stack compose) and `../photo-ui` (Angular). The
build plan is the source of truth for upcoming work. **Brand-new app with no users**: change APIs and schema
directly, no compatibility shims.

Built from `../../finances-service` (auth, security, error handling, user admin copied and adapted). Keep the
shared pieces behaving the same; when fixing a bug in one, check the other.

## Identity
- **Tech**: Spring Boot 4.0.6 · Java 25 · Maven · Lombok · Spring Data JPA · Bean Validation · Flyway ·
  PostgreSQL 18 · AWS SDK v2 (S3) · metadata-extractor · libvips CLI · ffmpeg/ffprobe CLI ·
  Testcontainers (PostgreSQL, MinIO)
- **Group**: `com.narvalo` · **Artifact**: `photo-service` · package `com.narvalo.photoservice`

## Architecture (3 layers, strict direction)
Controller → Service (interface + `service/impl`) → Repository; entities never leave services (static mappers in
`mapper/` build DTOs). Same package layout as finances-service: `config/ controller/ dto/{request,response}/
entity/ exception/ mapper/ repository/ security/ service/`, plus `storage/` (S3 behind `ObjectStorage`),
`processing/` (job queue, worker, metadata, image resizing, `VideoTools`, `ExternalCommand`) and `scanning/`
(`ScanWalker` background walks, `ScanRecorder` classification) and `usage/` (`UsageMeter`, the S3 request
interceptor). New DTOs are records.

## Domain (so far)
- **User**: copied from finances (email lower-cased + unique, BCrypt `passwordHash` nullable for Google-only users,
  `googleSubject`, `role`, `enabled`, `themePalette` + `themeBrightness`: how they like the site to look, null until chosen). Roles: ALBUM_VIEWER (only albums, no PIN), USER (library, PIN, makes albums), ADMIN.
  `SecurityConfig` ends with `anyRequest().hasAnyRole(USER, ADMIN)`, so new endpoints are closed to
  ALBUM_VIEWER unless opened on purpose. No public sign-up; bootstrap admin from `APP_ADMIN_EMAIL` /
  `APP_ADMIN_PASSWORD`. Deleting a user removes their refresh tokens and group memberships; 409 while they own
  media (trash included) or albums, or are a scan's target owner.
- **UserGroup** (`user_groups`; "groups" is an SQL keyword): name unique case-insensitively (service check → 409
  plus a unique index on `lower(name)`), optional description, `members` many-to-many via `user_group_members`.
  Admin-only CRUD at `/api/v1/admin/groups`; members are replaced as a whole (`PUT /{id}/members {userIds}`).
- **Auth** (unchanged from finances): HS256 access JWT (15 min, issuer `photo-service`), rotating refresh token in
  an `HttpOnly; Secure; SameSite=Strict; Path=/api/v1/auth` cookie stored as a SHA-256 hash, Google ID-token sign-in
  where the users table is the allowlist, per-IP auth rate limit and per-email login lockout.
- **Personal links** (`users.link_token_hash`, `link_expires_at`; `SignInLinks`): sign an ALBUM_VIEWER in without a password
  (`POST /auth/link`), made by admins only, one per user, for `app.security.link-ttl` (365 days). Link-only people have no
  email (null: check before using it). A session remembers its link's hash (`refresh_tokens.link_token_hash`) and every
  refresh compares it with the user's, so cancelling, replacing or a bigger role ends those sessions without revoking.
- **Tag** (`tags`): unique case-insensitively, whitespace-normalized; any user creates, admins rename/delete and
  **grant** it to groups (`tag_grants`, replaced as a whole). A grant is what shares items.
- **Media** (`media`, UUID id): owner, type, status `UPLOADING | IMPORTING → PROCESSING → READY | FAILED`, unique `sha256`
  (no duplicate files, ever), `originalKey` `originals/yyyy/mm/{id}.{ext}`, EXIF fields, `takenAt` + source, owner
  title/description, tags (`media_tags`). Derivatives (`media_derivatives`: THUMB 512 px, PREVIEW 2048 px, PLAYBACK
  H.264 MP4 for videos browsers can't play, CLIP: the grid's hover time-lapse for videos) at
  `derivatives/{id}/{kind}.{webp|jpg|mp4}`. Media timestamps are `Instant`s truncated to microseconds, set from
  `Clock` (no JPA auditing).
- **Trash**: `media.deleted_at`. `inTrash(false)` is part of every listing; grants don't apply to trashed items.
  Owner or admin trashes and restores (`guard.requireOwnerOrAdmin`); editing needs a restore first. `TrashPurger`
  (hourly) removes items after `app.processing.trash-retention`: S3 objects first, then the row, under a row lock.
  A trashed file still blocks duplicates (unique `sha256`); scans flag such matches with `matchedInTrash` so nobody
  deletes the last copy.
- **Sensitive items** (`media.sensitive`, set by the owner): locked for everyone, admins included, until they enter
  their own PIN (`users.pin_hash`, `PinService`). The PIN buys a 10-minute `UnlockTokens` JWT (own issuer, header
  `X-Unlock-Token`); `CurrentUser.unlocked()` checks it. Locked items leave the service without URLs, title or file name:
  in `MediaServiceImpl.summarize`, `detail` (423 `LockedException`), the text filter and `SimilarPhotoServiceImpl`.
  **Anything new that presigns or names an item must check it too.**
- **Albums** (`albums`, `album_items`, `album_opened_items`, `album_group_grants`, `album_user_grants`, `album_songs`; `AlbumServiceImpl`):
  content is the `pages` jsonb (`dto/album/`), themes and stickers are names only the UI knows. Sharing opens only the
  **album owner's own** items, inside the album; others' items stay with whoever sees them anyway, and their elements are
  stripped for non-editors, unless an admin opened them in that album (`Album.openedIds`; forgotten when they leave the
  pages). ALBUM_VIEWERs have no PIN, so sensitive items are left out for them altogether. People who only have the album never get an original's URL or file name: videos without a
  playback copy get one (a `PLAYBACK` job: lossless, without metadata), queued on save and at startup.
  `siteTheme` (`site_palette`, `site_brightness`) is the look the client gives the whole site while the album is open; a
  `MEDIA` element's `crop` says which part of the picture its frame shows, its `trim` which part of a video plays (the
  client seeks; no file is cut, so it hides nothing).
  `version` guards content saves (409); take the row lock before reading the album.
- **Days / timeline / facets**: `MediaStatistics` (Criteria aggregates over the same `Specification` as the listing).
  `GET /media/days` pages by day (cursor = a `yyyy-MM-dd`, older days only): per day the count and a stable sample
  ordered by `md5(uuid_send(id))` (the same every call, so browsers keep the thumbnails cached). A timeline month's
  cursor is a day cursor. `GET /media/summaries?ids=` refreshes up to 100 items in one call.
  `GET /media/ids` lists the caller's own matches (ids only, unpaged) for the UI's "select all".
- **Similar photos**: `PerceptualHash` (dHash of the thumbnail, stored in `media.dhash`), grouped in memory by
  `SimilarPhotoServiceImpl`: photos are bucketed by each of `distance + 1` hash slices and only bucket-mates are
  compared (pigeonhole: same result as all pairs, `SimilarPhotoServiceImplTest` proves it); null for videos.
  A discarded suggestion is a `SimilarDismissal` (a set of photos, any admin's): two photos sharing one don't count as
  alike, checked per pair while grouping.
- **RAW** (`MediaFormats.isRaw`): shown through the largest embedded JPEG (`RawPreview` scans for JPEG markers), always
  resized with `JavaImageResizer` so the RAW file's orientation is applied.
- **Uploads**: `POST /uploads` → presigned multipart part URLs (16 MiB parts) → browser PUTs to S3 →
  `/complete` → `processing_jobs` row. Stale `UPLOADING` rows are removed after 24 h (`MaintenanceScheduler`).
- **Processing**: `ProcessingWorker` polls and claims jobs with `UPDATE … FOR UPDATE SKIP LOCKED … RETURNING`
  (expired locks are reclaimed), runs `MediaProcessor` on virtual threads: download, verify SHA-256, EXIF
  (`MetadataReader`), resize (`VipsImageResizer` when `vipsthumbnail` is on the PATH, i.e. in Docker;
  `JavaImageResizer` fallback for JPEG/PNG/GIF/BMP on Windows), upload, `JobService.finish`. `JobService` holds
  the short transactions; no transaction spans I/O. Retryable failures back off (attempts² minutes) up to
  `maxAttempts`; `UnsupportedMediaException`/checksum mismatch fail at once. Every attempt is recorded in `job_attempts`
  (outcome, failing stage, tool detail, per-stage timings from `JobTrace`, bytes) for `GET /admin/jobs/{id}` and
  `/admin/jobs/stats`; a finished job logs one line with its stage timings. Videos: `VideoTools` runs ffprobe
  (metadata, rotation), ffmpeg (poster frame → THUMB/PREVIEW via the resizer, and a PLAYBACK copy unless
  `VideoInfo.browserSafe`), and a CLIP (`VideoTools.hoverClip`; a failure is only a note). `CLIP` jobs add the clip to
  videos already in the library (queued at startup by `JobService.queueMissingClips`) and never change their item,
  even when they fail; so do `PLAYBACK` jobs (`JobKind.changesItem`). External tools run through `ExternalCommand` (timeouts; stdout and stderr in **separate** temp files: ffprobe
  writes warnings to stderr even when it succeeds, and mixing them broke JSON parsing for every iPhone MOV). Tool
  failures carry `detail()` (command, exit code, output tail): `ToolFailedException` (retryable) or
  `UnsupportedMediaException`.
- **Scans** (`scans`, `scan_items`): admin-only. LOCAL (below `app.processing.import-root`, checked by
  `ImportPaths`) and S3 scans walk on a virtual thread per scan (`ScanWalker`, started after commit; `await(id)`
  in tests); BROWSER scans receive hashed items in batches (scan row locked per batch). Items are classified NEW /
  IN_LIBRARY / DUPLICATE_IN_SCAN / TRASHED / UNSUPPORTED / ERROR by SHA-256. Each item carries the date an imported file gets
  without its own (`ScanDateSource`; S3: `modification_time` tag → `year=/month=/day=` folder → stored time, see
  `CaptureDates`). Import: LOCAL/S3 create `IMPORTING` media + an
  IMPORT job (the processor copies the file in, re-checks the hash, then processes); BROWSER items are uploaded by
  the admin for the target owner (`UploadService.startUploadFor`). Sources are never written to, and an S3 import
  leaves their tags behind (copying tags needs `s3:PutObjectTagging`, which the service user doesn't have).
  Google Takeout: its JSON files (`TakeoutSidecar`) are read before the photos into `scan_sidecars` (rows live only
  while the scan runs) and matched by `TakeoutNames`, the one place that knows Google's naming quirks. The item, then
  the media, gets the date (`TAKEOUT`), location and description; `JobService.apply` lets the file's own go first,
  except a date more than a day off.
  Walks hash every file through `ScanWalker.Tracked`: the file being read is on the scan (`reading`, kept in
  memory), logged every 30 s, and checked for cancelling every 5 s; S3 objects over 16 MiB are read as parallel
  ranges in order (`RangedObjectStream`).
- **Presigned GETs** are cached in `S3ObjectStorage` and reused until a quarter of their TTL is left, so URLs
  stay stable and browsers cache images. Derivative keys get the longer `derivative-presign-ttl` (24 h).
  `download` fetches objects over 16 MiB as 8 MiB ranges, 8 at a time, pinned to the ETag: one connection to S3 ran
  at 0.9 MB/s on the server, eight at 4 MB/s.
- **Usage**: `S3UsageInterceptor` (on the S3 client) and `UploadServiceImpl.completeUpload` count requests and bytes
  in `UsageMeter`, flushed every minute (own transaction) to `usage_daily` (UTC days). Prices for the estimates:
  `usage_prices` (one row, set by an admin) or `app.usage.*` defaults. Browser GETs straight from S3 are invisible
  to the service, so they aren't counted.

## Access control rules (keep to these)
- Visible = owner, or ADMIN, or the item carries a tag granted to a group the user belongs to. Untagged = private.
- Only the owner edits tags and metadata (admins can trash and transfer ownership, never edit others' tags).
- Not visible → 404 (hides existence); visible but not allowed → 403. All checks go through one guard plus one
  reusable SQL visibility predicate; never query media by id without it.

## Core Non-Negotiables (same as finances-service)
- `@RequiredArgsConstructor` constructor injection only; services `@Transactional(readOnly = true)` at class level,
  writes add `@Transactional`; never on controllers.
- Separate request/response DTOs; validation in controllers (`@Valid`) and services (existence/business rules).
- Errors: `ResourceNotFoundException` 404, `DuplicateResourceException` 409, `ForbiddenException` 403,
  `IllegalArgumentException`/`IllegalStateException` 400 → `GlobalExceptionHandler` standard JSON. Never bare
  `RuntimeException`.
- Inject `Clock`, never `now()`. Get the caller from `CurrentUser`. `@Slf4j` in services; log ids, never emails or
  secrets.
- Entities: `@Getter`/`@Setter` + id-based `equals`/`hashCode`, hand-written `@Builder` constructor; never `@Data`.

## Database
- **Schema = Flyway** (`src/main/resources/db/migration`, PostgreSQL SQL) in **every** profile, tests included;
  Hibernate runs `ddl-auto=validate`. Every entity change needs a new `V<n>__*.sql`; never edit an applied one.
- Postgres-only features are fine (`citext`, `pg_trgm`, `jsonb`, `FOR UPDATE SKIP LOCKED`, functional indexes):
  there is no H2.
- `open-in-view` is off: load what a response needs inside the service transaction (`@EntityGraph`).

## Profiles and configuration
- `local`: dev + tests. Database from Testcontainers (`src/test/java/.../TestcontainersConfiguration`, postgres
  18-alpine); throwaway JWT secret. Run the app with `./mvnw.cmd spring-boot:test-run` (needs podman running).
- `postgres`: against the photo-database dev container (`SPRING_DATASOURCE_*`, `APP_JWT_SECRET` required).
- `prod`: set by the Docker image; datasource and secrets required, forward headers trusted, health only.
- Env vars: `APP_JWT_SECRET` (≥ 32 bytes), `APP_CORS_ALLOWED_ORIGINS`, `APP_ADMIN_EMAIL` / `APP_ADMIN_PASSWORD`,
  `APP_GOOGLE_CLIENT_ID`; media: `AWS_REGION`, `APP_S3_BUCKET`, `AWS_ACCESS_KEY_ID`/`AWS_SECRET_ACCESS_KEY` (empty =
  default AWS chain), `APP_S3_ENDPOINT`/`APP_S3_PUBLIC_ENDPOINT`/`APP_S3_PATH_STYLE` (S3-compatible stores),
  `APP_S3_PRESIGN_TTL` (default 1h), `APP_S3_DERIVATIVE_PRESIGN_TTL` (default 24h), `APP_S3_CREATE_BUCKET`;
  usage prices: `APP_PRICE_STORAGE_GB_MONTH`, `APP_PRICE_WRITE_PER_1000`, `APP_PRICE_READ_PER_1000`,
  `APP_PRICE_TRANSFER_OUT_GB`, `APP_FREE_TRANSFER_GB` (defaults: S3 Standard list prices); processing: `APP_PROCESSING_ENABLED`,
  `APP_PROCESSING_WORKERS`, `APP_PROCESSING_WORK_DIR`, `APP_TIME_ZONE` (zone for EXIF times without offset),
  `APP_TRASH_RETENTION` (default `30d`), `APP_FFMPEG`/`APP_FFPROBE` (default: on the PATH), `APP_IMPORT_ROOT` (default `/import`; set a local folder to
  try server scans on Windows).
- `postgres` profile also uses the photo-database dev **MinIO** (`localhost:9000`, bucket `photos` created on
  startup, `MINIO_ROOT_USER`/`MINIO_ROOT_PASSWORD`).
- `Dockerfile`: multi-stage, layered jar, non-root, runtime adds `ffmpeg` and `libvips-tools` for media
  processing.

## Testing
- JUnit 5 + Mockito unit tests (`@ExtendWith(MockitoExtension.class)`); controller/error-format tests with
  standalone MockMvc + `GlobalExceptionHandler`.
- Integration tests: annotate with `@IntegrationTest` (one shared context: PostgreSQL + MinIO containers, poller
  off, work and import folders in `target/it-<pid>`) + MockMvc with `springSecurity()`. Run queued
  jobs with `ProcessingWorker.drain()`; wait for scan walks with `ScanWalker.await(id)`. Video tests make clips
  with `TestVideos` (ffmpeg) and are skipped where ffmpeg isn't installed. Uploads in tests do
  what the browser does: PUT to the presigned URL with `java.net.http.HttpClient`.
  `TestDatabase.clear(context)` empties tables child-first and resets rate limits. Add new repositories to it in FK order.
- MinIO image: `cgr.dev/chainguard/minio:latest` (MinIO stopped publishing to Docker Hub and Quay; pulls of
  `minio/minio` fail with 403).
- PostgreSQL orders `uuid` byte-wise (= hex text order), unlike `UUID.compareTo`; compare `toString()` in tests.
- Jackson 3 rejects a missing JSON field for a primitive (`boolean`) record component with 400 "Malformed request
  body": use `Boolean` for optional flags in request DTOs.
- Testcontainers talks to podman through the Docker-compatible pipe; `podman machine start` first. The occasional
  `Connection refused` lines at startup are Ryuk retrying and are harmless.

## Build & Validation
- After any change: `./mvnw.cmd compile -q` and `./mvnw.cmd test -q` (all green).
- `GoogleLoginIntegrationTest` needs its own Spring context, so its own containers; podman on Windows often refuses the
  second set in one JVM ("Could not start container"). If only those 4 tests fail, run them alone with `-Dtest=`.
- The suite can run as two processes at once, after `./mvnw.cmd -q test-compile`: `./mvnw.cmd dependency:properties
  jacoco:prepare-agent surefire:test -Djacoco.destFile=target/jacocoA.exec -DtempDir=surefireA -Dtest='<patterns>'`
  (plain `surefire:test` fails: the pom's `argLine` needs the first two goals).
- Keep `API_DOCUMENTATION.md` in sync with every endpoint, DTO field, rule and error change.
- Windows (PowerShell + Git Bash); Python is not installed: use Node, sed or PowerShell for scripting.
