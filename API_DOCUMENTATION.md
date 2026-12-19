# Photo Service — API Reference

REST API for the photo album: users and groups, and (coming next) the media library with tag-based access control,
uploads to S3 and admin backfill scans.

- **Base URL**: `/api/v1`. In production the UI and API share one origin behind the edge proxy, so the UI calls the
  relative path `/api/v1`; locally the API runs at `http://localhost:8080/api/v1`.
- **Format**: JSON. Timestamps are ISO date-times (`2026-11-09T14:33:36.2435792`).
- **Source of truth**: if this document and the code disagree, the code wins. Update this file whenever an
  endpoint, DTO field, rule or error changes.

Contents: [Authentication](#authentication) · [Errors](#errors) · [Enums](#enums) · [Auth](#auth-endpoints) ·
[Current user](#current-user) · [Admin users](#admin-users) · [Admin groups](#admin-groups)


## Authentication

Every endpoint except `POST /auth/login`, `/auth/google`, `/auth/refresh` and `/auth/logout` requires an access
token:

```
Authorization: Bearer <accessToken>
```

### Session model (what the frontend must do)

| Token | Lifetime | Where it lives | How it's sent |
|---|---|---|---|
| **Access token** (JWT) | 15 minutes | **In memory only** (a service field — not localStorage) | `Authorization: Bearer …` header on every API call |
| **Refresh token** | 14 days, rotated on every use | `HttpOnly; Secure; SameSite=Strict` cookie scoped to `/api/v1/auth` — JavaScript can't read it | Automatically by the browser, **only if** the request uses `withCredentials: true` |

1. **Sign in** with `POST /auth/login` (or `POST /auth/google`) using `withCredentials: true`. Keep `accessToken`,
   `expiresAt` and `user` from the response.
2. **Call the API** with the Bearer header. An interceptor is the natural place.
3. **Refresh** with `POST /auth/refresh` (`withCredentials: true`, no body) shortly before `expiresAt`, or when a
   call returns **401**, then retry that call once. The response has the same shape as login.
4. **On page reload** the in-memory token is gone: call `/auth/refresh` at startup — if the cookie is still valid
   the user stays signed in; a 401 means show the login page.
5. **Sign out** with `POST /auth/logout` (`withCredentials: true`) and drop the in-memory token.

Rules worth knowing:
- A refresh token works **once**. Presenting an already-used one (e.g. two tabs refreshing at the same moment)
  is treated as theft and signs out every session from that login. Let a single place in the app own refreshing
  and share the in-flight request.
- If `/auth/refresh` returns 401, the session is over (expired, logged out, password changed, user disabled):
  go to the login page.
- Roles in the token: `USER` or `ADMIN`. Use `user.role` from the login response to show/hide admin screens; the
  server enforces it anyway (403).
- CORS: the API only accepts cross-origin browser calls (with credentials) from configured origins —
  `http://localhost:4200` locally (`APP_CORS_ALLOWED_ORIGINS`). In production the UI is served from the same
  origin, so CORS does not apply.

---

## Errors

Every error uses one format:

```json
{
  "timestamp": "2026-11-09T14:33:35.6774716",
  "status": 404,
  "error": "Not Found",
  "message": "Group not found with ID: 7",
  "path": "/api/v1/admin/groups/7"
}
```

Validation errors (400) add `fields`:

```json
{
  "status": 400, "error": "Bad Request", "message": "Validation failed", "path": "/api/v1/admin/groups",
  "fields": [ { "field": "name", "message": "Name is required" } ]
}
```

| Status | Meaning | Typical cause |
|---|---|---|
| 200 / 201 / 204 | OK / created / no content | 201 on create, 204 on delete and some actions |
| 400 | Bad request | Validation (`fields`), malformed JSON, missing/invalid query parameter, business rule (`message`) |
| 401 | Not authenticated | Missing/expired/invalid access token (`"Invalid or expired access token"`, `"Authentication is required"`), wrong credentials, invalid refresh token |
| 403 | Not allowed | You can see it but are not its owner (e.g. editing tags on someone else's photo); non-admin on `/admin/**`; Google user not registered |
| 404 | Not found | Doesn't exist **or you have no access to it** — other users' data is reported as not found |
| 409 | Conflict | Duplicate name/email, or deleting something still in use (e.g. a user who still owns media) |
| 429 | Too many requests | Auth rate limit or sign-in lockout (see [Auth endpoints](#auth-endpoints)); `Retry-After` header gives the wait in seconds |
| 500 | Server error | Generic `"An unexpected error occurred"` |

`message` is meant to be human-readable and can be shown to the user.

---

## Enums

| Enum | Values |
|---|---|
| `UserRole` | `USER`, `ADMIN` |

---

## Auth endpoints

| Method | Path | Auth | Body | Response |
|---|---|---|---|---|
| POST | `/auth/login` | public | `{ email, password }` | 200 `AccessToken` + refresh cookie |
| POST | `/auth/google` | public | `{ idToken }` | 200 `AccessToken` + refresh cookie |
| POST | `/auth/refresh` | refresh cookie | — | 200 `AccessToken` + new refresh cookie |
| POST | `/auth/logout` | refresh cookie | — | 204, cookie cleared |

All four must be called with `withCredentials: true`.

**`POST /auth/login`**

```json
{ "email": "me@admin.com", "password": "local-admin-password" }
```

Email is case-insensitive. Wrong email, wrong password and disabled account all return the same
401 `"Invalid email or password"`.

**Rate limits** (429 in the standard error format, with a `Retry-After` header in seconds; show `message`):
- Each client IP may make 20 requests per minute to `/auth/**` (all four endpoints together):
  `"Too many requests. Please wait a minute and try again."`
- After 5 failed password logins for one email (counted within 15 minutes, from any IP), password sign-in for
  that email is locked for 15 minutes, even with the correct password:
  `"Too many failed sign-in attempts. Try again in 12 minutes."`. Unknown emails are treated the same way, a
  successful login resets the count, and Google sign-in is not affected.
- A 429 from `/auth/refresh` does **not** mean the session is over (only 401 does); retry later.

**`AccessToken` response** (login, google, refresh):

```json
{
  "accessToken": "eyJhbGciOiJIUzI1NiJ9…",
  "tokenType": "Bearer",
  "expiresAt": "2026-11-09T19:48:35Z",
  "user": {
    "id": 1, "email": "me@admin.com", "displayName": "Administrator", "role": "ADMIN", "enabled": true,
    "passwordLogin": true, "googleLinked": false,
    "createdAt": "2026-11-09T14:32:58.094499", "updatedAt": "2026-11-09T14:32:58.094499"
  }
}
```

**`POST /auth/google`** — body `{ "idToken": "<credential from Google Identity Services>" }`. Signs in a user an
admin has already created with that Google account's email (and links the Google account on first use).
Errors: 401 invalid token / unverified email / email linked to a different Google account; 403
`"No account exists for <email>. Ask an administrator to add you."` or `"This account is disabled"`; 400 if
Google sign-in isn't configured on the server. Setup and an Angular snippet: [`docs/google-sign-in.md`](docs/google-sign-in.md).

**`POST /auth/refresh`** — 401 `"Invalid or expired refresh token"` when the session is over.

---

## Current user

| Method | Path | Body | Response |
|---|---|---|---|
| GET | `/users/me` | — | 200 `User` |
| PUT | `/users/me/password` | `{ currentPassword, newPassword }` | 204 |

`newPassword`: 12–72 characters. A wrong `currentPassword` → 400 `"Current password is incorrect"`. Changing the
password ends all of the user's sessions (refresh fails afterwards) — send them back to the login page.
Google-only users (`passwordLogin: false`) can't use this endpoint.

**`User`**: `{ id, email, displayName, role, enabled, passwordLogin, googleLinked, createdAt, updatedAt }`

---

## Admin users

ADMIN only (others get 403). There is no public sign-up: this is how users are created.

| Method | Path | Body | Response |
|---|---|---|---|
| GET | `/admin/users` | — | 200 `User[]` |
| GET | `/admin/users/{id}` | — | 200 `User` |
| POST | `/admin/users` | `{ email, displayName, password?, role }` | 201 `User` |
| PUT | `/admin/users/{id}` | `{ displayName, role, enabled, password? }` | 200 `User` |
| DELETE | `/admin/users/{id}` | — | 204 |

- **Create**: `email` must be valid and unique (409 otherwise; stored lower-cased). `password` is optional
  (12–72 chars) — leave it out for a user who will only sign in with Google.
- **Update**: all fields except `password` are required. Setting `password` resets it; resetting it or setting
  `enabled: false` signs the user out everywhere. An admin can't demote, disable or delete themselves (400).
- **Delete**: removes the user's group memberships; fails with 409 while the user still owns media.


---

## Admin groups

ADMIN only (others get 403). Groups are how photos are shared: an admin grants a tag to a group, and every member
can then see every item carrying that tag (tag grants arrive with the media library).

| Method | Path | Body | Response |
|---|---|---|---|
| GET | `/admin/groups` | — | 200 `Group[]` sorted by name |
| GET | `/admin/groups/{id}` | — | 200 `Group` |
| POST | `/admin/groups` | `{ name, description? }` | 201 `Group` |
| PUT | `/admin/groups/{id}` | `{ name, description? }` | 200 `Group` |
| PUT | `/admin/groups/{id}/members` | `{ userIds: number[] }` | 200 `Group` |
| DELETE | `/admin/groups/{id}` | — | 204 |

- `name`: required, at most 100 characters, trimmed, unique **case-insensitively** (409
  `"A group named 'Family' already exists"`). `description`: optional, at most 500 characters; blank is stored
  as `null`.
- **Members** are replaced as a whole: send the complete list (`[]` removes everyone). An unknown user id → 404
  `"User not found with ID: <id>"` and nothing changes.
- **Delete** removes the group and its memberships; the users are kept.

**`Group`**:

```json
{
  "id": 3, "name": "Family", "description": "Parents and kids",
  "members": [ { "id": 2, "email": "alice@example.com", "displayName": "Alice" } ],
  "createdAt": "2026-12-19T13:40:01.123456", "updatedAt": "2026-12-19T13:41:12.654321"
}
```

`members` is sorted by display name.
