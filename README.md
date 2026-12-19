# photo-service

Spring Boot API for the photo album. See `API_DOCUMENTATION.md` for the endpoints and `CLAUDE.md` for the
architecture and rules.

## Run locally

Needs Java 25 and podman (or Docker) running. The database is a throwaway PostgreSQL container that Testcontainers
starts and Flyway migrates:

```powershell
podman machine start
$env:APP_ADMIN_EMAIL = 'admin@example.com'; $env:APP_ADMIN_PASSWORD = 'local-admin-password'
./mvnw.cmd spring-boot:test-run          # http://localhost:8080/api/v1, profile "local"
```

Against the persistent dev database from `../photo-database` instead (profile `postgres`):

```powershell
$env:SPRING_PROFILES_ACTIVE = 'postgres'
$env:SPRING_DATASOURCE_PASSWORD = '<APP_DB_PASSWORD from ../photo-database/.env>'
$env:APP_JWT_SECRET = '<at least 32 bytes>'
./mvnw.cmd spring-boot:run
```

## Test

```powershell
./mvnw.cmd test        # unit + integration tests (integration tests start PostgreSQL 18 with Testcontainers)
```

## Container image

```powershell
podman build -t localhost/photo-service:latest .
```

Normally built and run by `../photo-database/compose.yaml`. Google sign-in setup: `docs/google-sign-in.md`.
