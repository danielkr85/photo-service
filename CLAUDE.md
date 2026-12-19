# Project Rules — Photo Service

Photo album REST API: users and groups (Google sign-in), and next the media library (photos + videos in S3),
tag-based access control, uploads and admin backfill scans. Sibling projects: `../photo-database` (PostgreSQL
runtime + full-stack compose) and `../photo-ui` (Angular). The build plan is the source of truth for upcoming
work. **Brand-new app with no users**: change APIs and schema directly, no compatibility shims.

Built from `../../finances-service` (auth, security, error handling, user admin copied and adapted). Keep the
shared pieces behaving the same; when fixing a bug in one, check the other.

## Identity
- **Tech**: Spring Boot 4.0.6 · Java 25 · Maven · Lombok · Spring Data JPA · Bean Validation · Flyway ·
  PostgreSQL 18 · Testcontainers
- **Group**: `com.narvalo` · **Artifact**: `photo-service` · package `com.narvalo.photoservice`

## Architecture (3 layers, strict direction)
Controller → Service (interface + `service/impl`) → Repository; entities never leave services (static mappers in
`mapper/` build DTOs). Same package layout as finances-service: `config/ controller/ dto/{request,response}/
entity/ exception/ mapper/ repository/ security/ service/`.

## Domain (so far)
- **User**: copied from finances (email lower-cased + unique, BCrypt `passwordHash` nullable for Google-only users,
  `googleSubject`, `role` USER/ADMIN, `enabled`). No public sign-up; bootstrap admin from `APP_ADMIN_EMAIL` /
  `APP_ADMIN_PASSWORD`. Deleting a user removes their refresh tokens and group memberships; it will fail with 409
  while they own media.
- **UserGroup** (`user_groups`; "groups" is an SQL keyword): name unique case-insensitively (service check → 409
  plus a unique index on `lower(name)`), optional description, `members` many-to-many via `user_group_members`.
  Admin-only CRUD at `/api/v1/admin/groups`; members are replaced as a whole (`PUT /{id}/members {userIds}`).
- **Auth** (unchanged from finances): HS256 access JWT (15 min, issuer `photo-service`), rotating refresh token in
  an `HttpOnly; Secure; SameSite=Strict; Path=/api/v1/auth` cookie stored as a SHA-256 hash, Google ID-token sign-in
  where the users table is the allowlist, per-IP auth rate limit and per-email login lockout.

## Access control rules (coming with media; keep to these)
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
  `APP_GOOGLE_CLIENT_ID`; with media: `AWS_REGION`, `APP_S3_BUCKET`, AWS credentials, `APP_PROCESSING_WORKERS`,
  `APP_PROCESSING_WORK_DIR`.
- `Dockerfile`: multi-stage, layered jar, non-root, runtime adds `ffmpeg` and `libvips-tools` for media
  processing.

## Testing
- JUnit 5 + Mockito unit tests (`@ExtendWith(MockitoExtension.class)`); controller/error-format tests with
  standalone MockMvc + `GlobalExceptionHandler`.
- Integration tests: `@SpringBootTest @Import(TestcontainersConfiguration.class) @ActiveProfiles("local")` +
  MockMvc with `springSecurity()`; `TestDatabase.clear(context)` empties tables child-first and resets rate
  limits. Add new repositories to it in FK order.
- Testcontainers talks to podman through the Docker-compatible pipe; `podman machine start` first. The occasional
  `Connection refused` lines at startup are Ryuk retrying and are harmless.

## Build & Validation
- After any change: `./mvnw.cmd compile -q` and `./mvnw.cmd test -q` (all green).
- Keep `API_DOCUMENTATION.md` in sync with every endpoint, DTO field, rule and error change.
- Windows (PowerShell + Git Bash); Python is not installed: use Node, sed or PowerShell for scripting.
