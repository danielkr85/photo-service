# Photo Service — API Reference

REST API for the photo album: users and groups, the photo and video library with tag-based access control, uploads
straight from the browser to S3 (MinIO locally), and admin backfill scans of folders and buckets.

- **Base URL**: `/api/v1`. In production the UI and API share one origin behind the edge proxy, so the UI calls the
  relative path `/api/v1`; locally the API runs at `http://localhost:8080/api/v1`.
- **Format**: JSON. Audit timestamps on users, groups and tags are local ISO date-times
  (`2026-11-09T14:33:36.2435792`); everything on media (`takenAt`, `createdAt`, URL expiry) is an instant in UTC
  (`2021-06-01T10:15:30Z`).
- **Source of truth**: if this document and the code disagree, the code wins. Update this file whenever an
  endpoint, DTO field, rule or error changes.

Contents: [Authentication](#authentication) · [Errors](#errors) · [Enums](#enums) · [Auth](#auth-endpoints) ·
[Current user](#current-user) · [Admin users](#admin-users) · [Admin groups](#admin-groups) ·
[Who sees what](#who-sees-what) · [Tags](#tags) · [Admin tags](#admin-tags) · [Uploads](#uploads) · [Media](#media) ·
[Trash](#trash) · [Albums](#albums) · [Admin media](#admin-media) · [Admin jobs](#admin-jobs) · [Admin scans](#admin-scans)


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
- Roles in the token: see `UserRole` below. Use `user.role` from the login response to show/hide screens; the server
  enforces it anyway (403).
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

A 409 on `POST /uploads` for a file already in the library adds `existingMediaId` (only if you can see that item).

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
| 403 | Not allowed | You can see it but are not its owner (e.g. editing tags on someone else's photo); non-admin on `/admin/**`; an albums-only account outside its albums; Google user not registered |
| 404 | Not found | Doesn't exist **or you have no access to it** — other users' data is reported as not found |
| 409 | Conflict | Duplicate name/email, or deleting something still in use (e.g. a user who still owns media), or saving an album somebody else changed meanwhile |
| 423 | Locked | The item is [sensitive](#sensitive-items) and the request has no current unlock token |
| 429 | Too many requests | Auth rate limit, or sign-in or PIN lockout (see [Auth endpoints](#auth-endpoints)); `Retry-After` header gives the wait in seconds |
| 500 | Server error | Generic `"An unexpected error occurred"` |

`message` is meant to be human-readable and can be shown to the user.

---

## Enums

| Enum | Values |
|---|---|
| `UserRole` | `ALBUM_VIEWER` (only `/albums` they were given, `/users/me`, `/users/me/password` and `/users/me/theme`; 403 everywhere else, the PIN included), `USER` (the library, and making and sharing albums), `ADMIN` (everything) |
| `MediaType` | `PHOTO`, `VIDEO` |
| `MediaStatus` | `UPLOADING` (bytes not all sent), `IMPORTING` (a scan import is copying the file in), `PROCESSING` (thumbnails being made), `READY`, `FAILED` (original kept, no thumbnails; see `processingError`) |
| `TakenAtSource` | `EXIF` (the file's own capture time), `FILE_MTIME` (the file's last-modified time), `FOLDER` (noon of the day in an imported file's `year=/month=/day=` folders), `TAKEOUT` (what Google Photos had, from a Takeout import), `UPLOAD` (upload time), `MANUAL` (set by the owner) |

---

## Auth endpoints

| Method | Path | Auth | Body | Response |
|---|---|---|---|---|
| POST | `/auth/login` | public | `{ email, password }` | 200 `AccessToken` + refresh cookie |
| POST | `/auth/google` | public | `{ idToken }` | 200 `AccessToken` + refresh cookie |
| POST | `/auth/link` | public | `{ token }` | 200 `AccessToken` + refresh cookie |
| POST | `/auth/refresh` | refresh cookie | — | 200 `AccessToken` + new refresh cookie |
| POST | `/auth/logout` | refresh cookie | — | 204, cookie cleared |

All five must be called with `withCredentials: true`.

**`POST /auth/login`**

```json
{ "email": "me@admin.com", "password": "local-admin-password" }
```

Email is case-insensitive. Wrong email, wrong password and disabled account all return the same
401 `"Invalid email or password"`.

**Rate limits** (429 in the standard error format, with a `Retry-After` header in seconds; show `message`):
- Each client IP may make 20 requests per minute to `/auth/**` (all five endpoints together):
  `"Too many requests. Please wait a minute and try again."`
- After 5 failed password logins for one email (counted within 15 minutes, from any IP), password sign-in for
  that email is locked for 15 minutes, even with the correct password:
  `"Too many failed sign-in attempts. Try again in 12 minutes."`. Unknown emails are treated the same way, a
  successful login resets the count, and Google sign-in is not affected.
- A 429 from `/auth/refresh` does **not** mean the session is over (only 401 does); retry later.

**`AccessToken` response** (login, google, link, refresh):

```json
{
  "accessToken": "eyJhbGciOiJIUzI1NiJ9…",
  "tokenType": "Bearer",
  "expiresAt": "2026-11-09T19:48:35Z",
  "user": {
    "id": 1, "email": "me@admin.com", "displayName": "Administrator", "role": "ADMIN", "enabled": true,
    "passwordLogin": true, "googleLinked": false, "linkExpiresAt": null,
    "createdAt": "2026-11-09T14:32:58.094499", "updatedAt": "2026-11-09T14:32:58.094499"
  }
}
```

**`POST /auth/google`** — body `{ "idToken": "<credential from Google Identity Services>" }`. Signs in a user an
admin has already created with that Google account's email (and links the Google account on first use).
Errors: 401 invalid token / unverified email / email linked to a different Google account; 403
`"No account exists for <email>. Ask an administrator to add you."` or `"This account is disabled"`; 400 if
Google sign-in isn't configured on the server. Setup and an Angular snippet: [`docs/google-sign-in.md`](docs/google-sign-in.md).

**`POST /auth/link`** — signs in an `ALBUM_VIEWER` with the secret of their [personal link](#personal-links), as often and
on as many devices as they like. The session (and its cookie) lasts as long as the link. 401
`"This link doesn't work any more. Ask for a new one."` if it is unknown, cancelled, replaced or expired, or the user is
disabled.

**`POST /auth/refresh`** — 401 `"Invalid or expired refresh token"` when the session is over.

---

## Current user

| Method | Path | Body | Response |
|---|---|---|---|
| GET | `/users/me` | — | 200 `User` |
| PUT | `/users/me/password` | `{ currentPassword, newPassword }` | 204 |
| PUT | `/users/me/theme` | `{ palette, brightness }` | 200 `User` |
| PUT | `/users/me/pin` | `{ pin, currentPin?, password? }` | 204 |
| POST | `/users/me/unlock` | `{ pin }` | 200 `{ unlockToken, expiresAt }` |

`newPassword`: 12–72 characters. A wrong `currentPassword` → 400 `"Current password is incorrect"`. Changing the
password ends all of the user's sessions (refresh fails afterwards) — send them back to the login page.
Google-only users (`passwordLogin: false`) can't use this endpoint.

`theme` is how the user likes the site to look, on every device: `palette` is a name only the client knows (lower-case
letters, digits, hyphens), `brightness` is `light`, `dark` or `auto` (follow the device). Null in `User` until chosen.

`pin` (4–12 digits) opens [sensitive items](#sensitive-items). The first one needs nothing else; replacing it takes
`currentPin` or, if it was forgotten, the account `password` (else 400). Five wrong PINs or passwords in a row on these
two endpoints → 429 for 15 minutes. `ALBUM_VIEWER` accounts have no PIN (403). `unlock` without a PIN set, or with a wrong one → 400.

**`User`**: `{ id, email, displayName, role, enabled, passwordLogin, googleLinked, linkExpiresAt, pinSet, theme, createdAt,
updatedAt }`. `email` is null for people who only use a [personal link](#personal-links); `linkExpiresAt` is null without one.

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
| POST | `/admin/users/{id}/link` | — | 201 `{ userId, token, expiresAt }` |
| DELETE | `/admin/users/{id}/link` | — | 204 (also without a link) |
| POST | `/admin/albums/{id}/guests` | `{ displayName }` (≤ 100) | 201 `{ album: Album, link: { userId, token, expiresAt } }` |

- **Create**: `email` must be valid and unique (409 otherwise; stored lower-cased). `password` is optional
  (12–72 chars) — leave it out for a user who will only sign in with Google.
- **Update**: all fields except `password` are required. Setting `password` resets it; resetting it or setting
  `enabled: false` signs the user out everywhere. An admin can't demote, disable or delete themselves (400).
- **Delete**: removes the user's group memberships. 409 while the user still owns media, trash included
  (transfer it first, see [Admin media](#admin-media)), while they own [albums](#albums), or while scans import for
  them (delete those first).

### Personal links

A link signs an `ALBUM_VIEWER` in without a password or Google account. `POST /admin/albums/{id}/guests` creates such a
user, without an email, and shares the album with them; `POST /admin/users/{id}/link` gives any `ALBUM_VIEWER` a link (400
for other roles). `token` is returned only this once (the server keeps a hash); the client puts it after the `#` of
`/open/{albumId}#{token}` and sends it to `/auth/link`.

- One link per user, for a year. A new one replaces it. Replacing, cancelling or a role other than `ALBUM_VIEWER` ends the
  link and the sessions started with it, once their access token expires (15 minutes at most); other sign-ins go on.
- Whoever has the link can use it. So links open albums only, and only admins make them: whoever makes one could see
  everything others share with that user.
- Users without an email can't get a password or another role (400).


---

## Admin groups

ADMIN only (others get 403). Groups are how photos are shared: an admin grants a tag to a group, and every member
can then see every item carrying that tag (see [Admin tags](#admin-tags)). Deleting a group also removes its tag
grants.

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

---

## Who sees what

Every media endpoint applies one rule. An item is **visible** to you if:

- you own it (all statuses, unfinished uploads included);
- you are an ADMIN and it has been uploaded (`IMPORTING`, `PROCESSING`, `READY` or `FAILED`); or
- it is `READY`, not in the trash, and carries at least one tag that an admin has shared with a group you belong to.

Untagged items, and items whose tags aren't shared with any of your groups, are private to the owner. Only the
**owner** changes an item's tags and metadata — admins can't, but they can trash, restore and transfer any item. Not visible → **404** (its existence stays
hidden); visible but not yours to change → **403**.

[Albums](#albums) are separate: sharing one shows its items inside that album only and changes nothing here.

---

## Tags

Any signed-in user.

| Method | Path | Body | Response |
|---|---|---|---|
| GET | `/tags` | — | 200 `Tag[]` sorted by name |
| POST | `/tags` | `{ name }` | 201 `Tag` |

- `name`: required, at most 100 characters; trimmed and inner whitespace collapsed (`" Holidays  2024 "` →
  `"Holidays 2024"`). Unique case-insensitively: 409 `"A tag named 'Holidays 2024' already exists"`.

**`Tag`** — `sharedWith` lists the groups whose members see items carrying the tag (sorted by name; `[]` = shares
nothing):

```json
{ "id": 4, "name": "Holidays 2024", "sharedWith": [ { "id": 3, "name": "Family" } ] }
```

---

## Admin tags

ADMIN only.

| Method | Path | Body | Response |
|---|---|---|---|
| PUT | `/admin/tags/{id}` | `{ name }` | 200 `Tag` (rename; same rules and 409 as create) |
| PUT | `/admin/tags/{id}/grants` | `{ groupIds: number[] }` | 200 `Tag` |
| DELETE | `/admin/tags/{id}` | — | 204 |

- **Grants** are replaced as a whole (`[]` stops sharing). Unknown group → 404 `"Group not found with ID: <id>"`
  and nothing changes.
- **Delete** removes the tag from every item, which can make items private again.

---

## Uploads

The browser sends file bytes **directly to S3** using presigned URLs; the API never receives them.

1. Hash the file (SHA-256, lower-case hex) and `POST /uploads`.
2. Split the file into `partSize` chunks. PUT chunk `n` (bytes `(n-1)*partSize` up to `n*partSize`) to `parts[n-1].url`
   with no `Authorization` header. Keep each response's `ETag` header (the bucket's CORS exposes it).
3. `POST /uploads/{mediaId}/complete` with every part number and ETag. The item becomes `PROCESSING`; a background
   worker checks the SHA-256, reads the metadata (EXIF for photos, ffprobe for videos) and makes the thumbnail and
   preview (and for videos a browser-playable copy when needed), then it becomes `READY` (or `FAILED`).

| Method | Path | Body | Response |
|---|---|---|---|
| POST | `/uploads` | `{ filename, size, mimeType, sha256, lastModified? }` | 201 `Upload` |
| POST | `/uploads/{mediaId}/complete` | `{ parts: [ { partNumber, etag } ] }` | 200 `MediaDetail` |
| DELETE | `/uploads/{mediaId}` | — | 204 (abandon; owner only) |

- `filename`: required, at most 255. `size`: bytes, 1 to 50 GiB. `sha256`: 64 lower-case hex characters.
  `lastModified`: the file's last-modified instant; used as the capture time when the photo has no EXIF date
  (ignored if in the future or before 1826).
- `mimeType`: may be `""` (Windows browsers send no type for HEIC): the file extension decides then. Accepted:
  photos JPEG, PNG, GIF, WebP, HEIC/HEIF, TIFF, BMP and camera RAW (DNG, CR2, CR3, NEF, ARW, RAF, ORF, RW2; always
  decided by the extension); videos MP4, MOV, M4V, 3GP, AVI, MKV, WebM; anything else → 400.
- **Duplicates**: a file whose SHA-256 is already in the library → 409 `"This file is already in the library"` with
  `existingMediaId` if you can see it (`"This file is in the trash; restore it instead of uploading it again"` if
  that item is in the trash). Your own unfinished upload of the same file is discarded and started over.
- **Complete**: the parts must be numbered 1..`parts.length` from `Upload`, each once (else 400). A wrong
  ETag → 400. If the stored size doesn't match `size`, the upload is discarded (400): start again. Completing twice
  → 400 `"This upload is already complete"`.
- Uploads not completed within 24 hours are removed. Presigned URLs expire at `expiresAt` (1 hour by default).
- If the bytes don't match `sha256`, processing fails permanently: status `FAILED`, `processingError`
  `"The uploaded file doesn't match its checksum"`.

**`Upload`**:

```json
{
  "mediaId": "6a1f…", "partSize": 16777216, "expiresAt": "2026-12-19T15:44:00Z",
  "parts": [ { "partNumber": 1, "url": "https://bucket.s3…/originals/2026/12/6a1f….jpg?partNumber=1&uploadId=…" } ]
}
```

---

## Media

| Method | Path | Body | Response |
|---|---|---|---|
| GET | `/media` | query below | 200 `MediaPage` |
| GET | `/media/days` | `cursor`, `days`, `sample` + the listing's filters | 200 `MediaDaysPage` |
| GET | `/media/summaries?ids=a,b,…` | — | 200 `MediaSummary[]` (1–100 ids) |
| GET | `/media/ids` | the listing's filters | 200 `uuid[]` (your own items only) |
| GET | `/media/{id}` | — | 200 `MediaDetail` |
| PATCH | `/media/{id}` | `{ title?, description?, takenAt? }` | 200 `MediaDetail` (owner) |
| PUT | `/media/{id}/tags` | `{ tagIds: number[] }` | 200 `MediaDetail` (owner; replaces all tags) |
| POST | `/media/bulk/tags` | `{ mediaIds: uuid[], add?: number[], remove?: number[] }` | 200 `{ updated }` |
| POST | `/media/bulk/sensitive` | `{ mediaIds: uuid[], sensitive: boolean }` (1–500) | 200 `{ updated }` (owner) |
| GET | `/media/timeline` | the listing's filters | 200 `[ { month, count, cursor } ]` |
| GET | `/media/facets` | — | 200 `{ cameras: string[] }` |
| DELETE | `/media/{id}` | — | 204 (owner or admin; moves it to the [trash](#trash)) |
| POST | `/media/{id}/restore` | — | 200 `MediaDetail` (owner or admin) |
| POST | `/media/bulk/trash`, `/media/bulk/restore` | `{ mediaIds: uuid[] }` (1–500) | 200 `{ updated }` |

**Listing** (`GET /media`): newest first by `takenAt` (ties by id), never including unfinished uploads. All
parameters are optional and combine with AND:

| Parameter | Meaning |
|---|---|
| `cursor` | `nextCursor` from the previous page; omit for the first page. Malformed → 400 |
| `size` | 1–100, default 50 |
| `type` | `PHOTO` or `VIDEO` |
| `from`, `to` | `yyyy-MM-dd`, inclusive, in the household time zone (`APP_TIME_ZONE`) |
| `tags` | comma-separated tag ids; with `tagMode=any` (default) items carrying any of them, `all` items carrying every one |
| `untagged` | `true`: only items with no tags |
| `owner` | `me`, `others`, or a user id |
| `q` | case-insensitive text in title, description or file name |
| `camera` | exact camera model (see `/media/facets`) |
| `hasLocation` | `true`: only items with GPS coordinates |
| `sensitive` | `true`: only sensitive items |
| `trash` | `true`: list the trash instead of the library |

Paging is by keyset: items added while scrolling never shift or repeat pages. `nextCursor` is `null` on the last
page.

**Days** (`GET /media/days`): the library a day at a time, for a grid that shows a few items per day and expands on
request. `{ days: [ { date, count, items } ], nextCursor }`, newest day first: `date` is `yyyy-MM-dd` in the household
time zone, `count` how many items match that day, `items` up to `sample` of them (newest first). The sample is
pseudo-random but **the same on every call** (ordered by a hash of the id), so browsers reuse cached thumbnails.
`days` is 1–60 (default 10), `sample` 1–50 (default 8). `cursor` is a day: only older days are listed; pass
`nextCursor` back (null = no older days). A malformed cursor or out-of-range size → 400. To list a whole day, call
`GET /media` with `from` and `to` set to its `date`.

**Summaries** (`GET /media/summaries`): the current `MediaSummary` of each given item you can see, in no particular
order; items you can't see, in the trash or still uploading are left out. For refreshing items that are processing
in one request. More than 100 ids → 400.

**Ids** (`GET /media/ids`): the ids of **all** items matching the filters that are yours, newest first, not paged. For
"select all": items shared with you are left out because only the owner can tag them. Send them to the bulk calls in
batches of at most 500.

**Timeline**: how many of the matching items were taken in each month (`month` is `yyyy-MM` in the household time
zone), newest first, months without items left out. A month's `cursor` is a `GET /media/days` cursor (the first day
of the next month), so the same filters list days from that month's newest on. **Facets**: the camera models among the items you can see.

**Editing** (owner only; 400 `"This item is in the trash; restore it first"`): `title` (at most 255) and `description` (at most 4000) are replaced each time —
omitted, `null` or blank clears them. `takenAt` changes only when present and sets `takenAtSource` to `MANUAL`.
Unknown tag id → 404 `"Tag not found with ID: <id>"`.

**Bulk tags**: at most 500 items. All-or-nothing: every item must be yours (else 404/403 and nothing changes); a
tag can't be both added and removed (400).

### Sensitive items

The owner marks items as sensitive with `/media/bulk/sensitive` (all-or-nothing, like bulk tags). From then on **everyone
who can see the item, its owner and admins included**, gets it locked until they enter their own PIN:

- `POST /users/me/unlock` returns an `unlockToken` valid for 10 minutes. Send it as `X-Unlock-Token` with every
  request; keep it in memory only. It works for that user alone and isn't an access token.
- Without it, a sensitive `MediaSummary` has `locked: true` and `null` for `title`, `thumbUrl` and `clipUrl`; everything
  that returns a `MediaDetail` gives 423 and changes nothing; `q` doesn't match sensitive items; similar photos come
  without names, tags and thumbnail.
- Marking needs a PIN to be set (400). Unmarking needs the unlock token (423). Bulk tags, trash and restore work on
  locked items.
- Presigned URLs handed out while unlocked keep working until they expire: clients must stop showing them when they lock.

**Hover clips**: a video's `MediaSummary` carries `clipUrl`: a silent time-lapse of the whole video (32 frames at 8
fps, short side 240 px, H.264 MP4, a few hundred KB) for grids to play while the pointer rests on it; `null` for
photos and until it is made. Videos processed before hover clips existed get one in the background after the service
starts (a `CLIP` job, see [Admin jobs](#admin-jobs)).

**URLs**: `thumbUrl`, `previewUrl` and `originalUrl` are presigned S3 GET URLs. Use them directly in
`<img>` or as links, **without** an `Authorization` header. They stay the same for a while, so browsers cache the
images, and are valid until at least `urlsExpireAt`. Thumbnail, preview and playback URLs live longer
(`APP_S3_DERIVATIVE_PRESIGN_TTL`, default 24 h) than original ones (`APP_S3_PRESIGN_TTL`, default 1 h): they are what
grids load in bulk, and a URL that stays the same is a browser cache hit. Fetch the item again for fresh ones. `originalUrl` downloads
the file under its original name. Thumbnails (longest edge 512 px) and previews (2048 px) are upright and carry no
metadata (no GPS). They are WebP in production; machines without libvips write JPEG. Before processing finishes
they are `null`. RAW files are shown through the largest JPEG the camera embedded in them (`width`/`height` are that
picture's); one without any fails with `"This RAW file has no embedded preview to show"`.

**Videos**: the thumbnail and preview come from a frame about a second in. `durationMs`, `videoCodec` and
`audioCodec` come from ffprobe; capture time and location from the file's QuickTime/MP4 tags. `playbackUrl`
(READY videos only, else `null`) is what a `<video>` element should play: the original if every browser can play
it (H.264 8-bit in MP4/MOV with AAC/MP3 or no audio), otherwise an H.264/AAC MP4 copy (longest edge at most
1920 px). S3 serves both with range requests, so seeking works. Machines without ffmpeg fail videos with
`processingError` `"Video processing needs ffmpeg, which isn't installed here"`.

**`MediaPage`**:

```json
{
  "items": [ {
    "id": "6a1f…", "type": "PHOTO", "status": "READY", "takenAt": "2021-06-01T10:15:30Z",
    "width": 4032, "height": 3024, "durationMs": null, "title": null,
    "ownerId": 2, "mine": true, "sensitive": false, "locked": false, "thumbUrl": "https://…", "clipUrl": null,
    "purgeAt": null
  } ],
  "nextCursor": "MjAyMS0wNi0wMVQxMDoxNTozMFp8NmExZi4uLg"
}
```

`width`/`height` are upright (EXIF rotation applied) and `null` until processed.

**`MediaDetail`**:

```json
{
  "id": "6a1f…", "type": "PHOTO", "status": "READY",
  "owner": { "id": 2, "displayName": "Alice" }, "mine": true, "canEdit": true,
  "canTrash": true, "sensitive": false, "deletedAt": null, "purgeAt": null,
  "originalFilename": "IMG_0042.HEIC", "sizeBytes": 2483112, "mimeType": "image/heic",
  "width": 3024, "height": 4032, "durationMs": null,
  "takenAt": "2021-06-01T10:15:30Z", "takenAtSource": "EXIF",
  "cameraMake": "Apple", "cameraModel": "iPhone 13", "lens": "iPhone 13 back camera 5.1mm f/1.6",
  "iso": 50, "fNumber": 1.6, "exposureTime": "1/1124", "focalLength": 5.1,
  "latitude": 40.6892, "longitude": -74.0445, "videoCodec": null, "audioCodec": null,
  "title": "Sunset", "description": null, "processingError": null,
  "tags": [ { "id": 4, "name": "Holidays 2024", "sharedWith": [ { "id": 3, "name": "Family" } ] } ],
  "thumbUrl": "https://…", "previewUrl": "https://…", "originalUrl": "https://…", "playbackUrl": null,
  "urlsExpireAt": "2026-12-19T15:44:00Z", "createdAt": "2026-12-19T14:44:00Z"
}
```

`canEdit` is true only for the owner, and never in the trash; `canTrash` for the owner and admins. `deletedAt` and
`purgeAt` are set while the item is in the trash. Capture time without an offset in the EXIF is read in the household time
zone (`APP_TIME_ZONE`).

---

## Trash

Deleting moves an item to the trash. There it disappears from the library, the timeline and everyone it was shared
with; the owner and admins can still open and restore it (`GET /media?trash=true`: your own trashed items, for admins
everyone's). Tags are kept, so a restored item is shared as before.

- After 30 days (`APP_TRASH_RETENTION`, e.g. `30d`) an hourly job removes the item and its files **for good**.
  `purgeAt` says when.
- Bulk calls are all-or-nothing (404/403 if any item isn't yours; admins may act on any). `updated` counts only items
  that changed.
- Items still `UPLOADING` or `IMPORTING` can't be trashed (400).
- A trashed file still counts as a duplicate for uploads and scans until it is purged.

---

## Albums

Themed albums: pages with photos, videos, stickers and text placed on them, plus music. Reading is for every signed-in
user; everything else takes the role `USER` or `ADMIN` (403).

| Method | Path | Body | Response |
|---|---|---|---|
| GET | `/albums` | — | 200 `AlbumSummary[]`, latest change first |
| GET | `/albums/{id}` | — | 200 `Album` |
| POST | `/albums` | `{ title, theme, pages }` | 201 `Album` |
| PUT | `/albums/{id}` | `{ version, title, description, theme, siteTheme, pages, music }` | 200 `Album` (409 if `version` is outdated) |
| DELETE | `/albums/{id}` | — | 204 (its items stay in the library; its songs are deleted) |
| GET | `/albums/sharing-options` | — | 200 `{ groups: [ { id, name } ], users: [ { id, name } ] }` |
| PUT | `/albums/{id}/sharing` | `{ groupIds, userIds }` (replaced as a whole) | 200 `Album` |
| PUT | `/admin/albums/{id}/opened-items` | `{ mediaIds, opened }` (1–500), ADMIN only | 200 `Album` (404 for items not in the saved album) |
| POST | `/albums/{id}/songs` | `{ filename, size }` | 201 `{ songId, partSize, parts: [ { partNumber, url } ], expiresAt }` |
| POST | `/albums/{id}/songs/{songId}/complete` | `{ parts: [ { partNumber, etag } ] }` | 200 `Album` |
| DELETE | `/albums/{id}/songs/{songId}` | — | 200 `Album` |

**Who**: an album is visible to its owner, admins, the users it is shared with and the members of the groups it is
shared with (else 404). Admins can also share it with someone new through a [personal link](#personal-links). Only the owner (unless they have become an `ALBUM_VIEWER`) and admins change, share and delete it (else
403).

**What they see of the items**: sharing an album opens the **album owner's own** items in it to everyone it is shared
with, inside the album only: they get pictures and a playable copy, never the original file or its name, and the library
endpoints still answer 404. Items of other owners (`opened: false`) appear only to people who see them in the library
anyway; for the others the elements are left out of `pages`. An admin can open such items to everyone the album is shared
with (`/admin/albums/{id}/opened-items`), in that album only and until closed again or taken off the pages. The same goes for items in the trash. Editors get all
elements, with no matching entry in `items` for those they can't see. [Sensitive items](#sensitive-items) are
`locked`, without URLs, until the viewer unlocks them with their own PIN; an `ALBUM_VIEWER` has none, so for them
sensitive items are left out as if they weren't there.

**`Album`**: `{ id, title, description, theme, siteTheme, ownerName, mine, canEdit, version, pages, items, music, songs,
sharing, createdAt, updatedAt }`. `sharing` (`{ groups, users }`, as in the options) is null unless `canEdit`.
- `siteTheme`: `{ palette, brightness }`, the look the whole site takes on while the album is open. `palette` as in
  [`/users/me/theme`](#current-user), `brightness` is `light` or `dark`; null keeps the viewer's own. Both null at first.
- `items`: `{ id, type, width, height, durationMs, opened, ownerName, sensitive, locked, thumbUrl, previewUrl,
  clipUrl, playbackUrl }`. `ownerName` is whose item it is, for editors, if not the album owner's; else null. `playbackUrl` is null for photos, and for people who only have the album until a copy without the
  original's metadata (location, camera) has been made.
- `songs`: `{ id, filename, sizeBytes, url }` in the order added. MP3 or M4A, at most 50 MB each and 20 per album. The
  file is PUT in parts to the presigned URLs like an [upload](#uploads). 400 if the stored size isn't the announced one.
- `music`: `{ kind: NONE | TUNE | SONGS, tune }`; `tune` is a name the client knows, required for `TUNE`.

**`AlbumSummary`**: `{ id, title, description, theme, ownerName, mine, canEdit, shared, pageCount, coverColor, coverUrl,
updatedAt }`. The cover is the first item the caller may see.

**Pages** (1–60): `{ id, background: { color, pattern, animation }, transition, elements }`. A page is 1200 × 900 units. Up to 80 elements,
later ones on top: `{ id, kind, x, y, width, height, rotation, … }`, where `x`/`y` is the upper left corner before
turning by `rotation` degrees around the centre. By `kind`:
- `MEDIA`: `mediaId`, `frame` (`{ style, color, width }`, width 0–80; or null), `caption` (≤ 200 or null),
  `crop` (`{ x, y, zoom }`, or null for the middle): the part of the picture in the frame. The picture always fills the
  frame; `zoom` (1–5) enlarges it from there, and `x`/`y` (0–1) place the frame across what sticks out: 0 shows the
  left/upper edge, 1 the right/lower one. `trim` (`{ startMs, endMs }`, at least 500 ms apart, or null for all): the
  part of a video that the client plays. Only a matter of showing: `playbackUrl` is still the whole video
- `STICKER`: `sticker` (`theme/name`)
- `TEXT`: `text` (≤ 500), `font`, `fontSize` (8–300), `color`

`animation` is what moves over the background, behind the elements (null: nothing).
`transition` is how the page appears when it is turned to (null: the client's default). Themes, patterns, animations, transitions,
frame styles, stickers, fonts and tunes are names (lower-case letters, digits, hyphens) that only the
client gives a meaning. Colours are `#rrggbb` in lower case. Newly placed items must be visible to the caller and
`READY` (404 otherwise); items already on the pages may stay whoever saves, and those purged meanwhile are dropped.
`version` goes up with every PUT; sharing and songs don't change it.

---

## Admin media

ADMIN only.

| Method | Path | Body | Response |
|---|---|---|---|
| PUT | `/admin/media/{id}/owner` | `{ ownerId }` | 200 `MediaDetail` |
| GET | `/admin/media/similar?distance=4` | — | 200 `{ totalGroups, groups: [ { dismissalId, mediaIds, photos: [ … ] } ] }` |
| GET | `/admin/media/similar/dismissals` | — | 200, as above: the discarded suggestions, latest first |
| POST | `/admin/media/similar/dismissals` | `{ mediaIds }` (2–10,000) | 201 `{ id }` |
| DELETE | `/admin/media/similar/dismissals/{id}` | — | 204 (404 if unknown) |

- **Transfer**: the item keeps its tags, so sharing doesn't change; the previous owner loses it unless it is shared
  with them. Unknown user → 404.
- **Similar photos**: photos that look alike although their files differ (resized, re-compressed), by a 64-bit
  difference hash. `distance` is how many bits may differ, 0 (strictest) to 10 (else 400); photos of a different shape
  are never grouped. At most 100 groups of 50 photos are returned (`totalGroups` counts all), largest picture first;
  `mediaIds` lists all of a group's photos.
  Each photo has `id, originalFilename, title, sizeBytes, mimeType, width, height, takenAt, day, ownerId, ownerName,
  tags: [ { id, name } ], locked, thumbUrl`; `day` (yyyy-MM-dd, household time zone) fits the `from`/`to` filters of
  `/media`. Videos, trashed items and very plain pictures are left out.
- **Discarding a suggestion**: photos discarded together no longer count as alike, at any distance. Each can still be
  suggested with others, so a copy added later brings up a group again. Unknown ids → 404. The list of discarded
  suggestions leaves out those with fewer than two photos outside the trash; `dismissalId` is null everywhere else.

---

## Admin jobs

Background processing, ADMIN only. Jobs of trashed items are left out.

| Method | Path | Body | Response |
|---|---|---|---|
| GET | `/admin/jobs?status=FAILED&page=0&size=50` | — | 200 `JobPage` (most recently changed first; size 1–200) |
| GET | `/admin/jobs/stats` | — | 200 `JobStats` |
| GET | `/admin/jobs/{id}` | — | 200 `JobDetail` (404 if unknown) |
| POST | `/admin/jobs/{id}/retry` | — | 204 (400 unless it has failed) |
| POST | `/admin/jobs/retry` | — | 200 `{ updated }` (every failed job) |

A retried job starts over with a full set of attempts and its item goes back to `PROCESSING` (a `CLIP` job, which only
adds a video's hover clip, or a `PLAYBACK` job, which makes the copy album viewers play, never changes its item: when
it fails the video stays `READY`, just without it). Imports that fail before
the file is copied don't appear here: see the scan's items.

**`JobPage`**: `{ items, page, size, totalItems, totalPages, counts: { "PENDING": 0, "RUNNING": 0, "FAILED": 2 } }` with
items `{ id, mediaId, kind (PROCESS | IMPORT | CLIP | PLAYBACK), status, attempts, error, originalFilename, ownerName, runAfter,
updatedAt }`.

**`JobDetail`**: the job's fields plus the file (`mediaId, originalFilename, mediaType, mimeType, sizeBytes,
mediaStatus, ownerName, inTrash`), where an import came from (`scanId`, `sourcePath`; null otherwise) and
`history`: every attempt, newest first, `{ attempt, startedAt, finishedAt, outcome (DONE | RETRY | FAILED), stage,
error, detail, durationMs, timings, bytesDownloaded, bytesUploaded }`. `stage` is where it failed (`COPY`,
`DOWNLOAD`, `VERIFY`, `METADATA`, `RAW_PREVIEW`, `PROBE`, `POSTER`, `RESIZE`, `TRANSCODE`, `CLIP`, `UPLOAD`, `SAVE`);
`detail` is the failing tool's command, exit code and output (or the exception), followed by any warnings;
`timings` maps lower-case stage names to milliseconds. A failed import whose file was never copied is deleted with
its history (see the scan's items).

**`JobStats`**: `{ workers, pending, running, failed, doneLastHour, doneLast24h, failedLast24h, byType: [ { type,
count, averageMs } ], averageStageMs: { "download": 410, … }, etaMinutes }`. Averages cover the last 24 hours;
`etaMinutes` is the queue at the last hour's pace (null when nothing finished in the last hour).

---

## Admin usage

Cloud usage and cost estimates, ADMIN only.

| Method | Path | Body | Response |
|---|---|---|---|
| GET | `/admin/usage` | — | 200 `Usage` |
| PUT | `/admin/usage/prices` | `{ storagePerGbMonth, writePer1000, readPer1000, transferOutPerGb, freeTransferGb }` | 200 `Usage` |
| DELETE | `/admin/usage/prices` | — | 200 `Usage` (back to the configured defaults) |

The service counts its own S3 requests and bytes (writes: PUT/copy/multipart; reads: GET/HEAD/list; deletes) and the
parts browsers upload, per UTC day. Files browsers load straight from S3 (thumbnails, previews, videos, downloads)
never pass through the service and **aren't counted**; AWS's bill is the real figure.

**`Usage`**: `{ generatedAt, region, storage, periods, days, prices, defaults }`.
- `storage`: `{ originals, derivatives, trash: { count, bytes }, totalBytes, estimatedMonthlyCost }` from the
  database.
- `periods`: this month and last month (UTC), `{ label, from, to, writeRequests, readRequests, deleteRequests,
  browserUploadParts, downloadedBytes, uploadedBytes, browserUploadedBytes, requestCost, transferCost }`.
  `transferCost` applies the free allowance, which AWS shares across the whole account.
- `days`: the last 30 days, `{ day, writeRequests (with browser parts), readRequests, downloadedBytes, uploadedBytes }`.
- `prices`: what the estimates use, in USD, plus `custom` (an admin set them, on `updatedAt`); `defaults`: the
  configured ones (`APP_PRICE_STORAGE_GB_MONTH`, `APP_PRICE_WRITE_PER_1000`, `APP_PRICE_READ_PER_1000`,
  `APP_PRICE_TRANSFER_OUT_GB`, `APP_FREE_TRANSFER_GB`; S3 Standard list prices). A GB is 2^30 bytes.

Saving prices: every field is required, 0 or more (400 with `fields` otherwise); they replace the previous ones as a
whole.

---

## Admin scans

Backfill and dedupe. A scan walks a folder or bucket prefix, hashes every photo and video (SHA-256) and classifies
each file against the library, so new files can be imported and copies found. **Sources are only read, never
changed or deleted**: IN_LIBRARY and DUPLICATE_IN_SCAN rows are candidates for you to delete at the source —
except IN_LIBRARY rows with `matchedInTrash`, whose library copy will be purged unless it is restored.

| Source | What it reads | How items arrive | How NEW items are imported |
|---|---|---|---|
| `LOCAL` | a folder below the server's import root (`APP_IMPORT_ROOT`, `/import` in the container, mounted read-only) | the server walks it in the background | `POST …/import`: the server copies the file into the bucket |
| `BROWSER` | a folder on the admin's computer | the browser hashes files and posts them in batches | `POST …/items/{itemId}/upload`, then the usual upload PUTs and `/uploads/{mediaId}/complete` |
| `S3` | `bucket` + `prefix` (any bucket the service's credentials can read) | the server lists and reads the objects in the background | `POST …/import`: server-side copy into the library bucket |

All endpoints are ADMIN only.

| Method | Path | Body | Response |
|---|---|---|---|
| GET | `/admin/scans` | — | 200 `Scan[]` (newest first) |
| POST | `/admin/scans` | `{ source, root?, bucket?, prefix?, targetOwnerId }` | 201 `Scan` |
| GET | `/admin/scans/folders?path=` | — | 200 `{ path, parent, folders[] }` (sub-folders of the import root; `path` relative, `""` = root) |
| GET | `/admin/scans/{id}` | — | 200 `Scan` |
| POST | `/admin/scans/{id}/sidecars` | `{ files: [ { path, content } ] }` (1–500, `content` ≤ 100,000 characters) | 200 `{ accepted: [path] }` (BROWSER, running, before any items) |
| POST | `/admin/scans/{id}/items` | `{ items: [ { path, size, lastModified?, sha256?, error? } ] }` (1–1000) | 200 `Scan` (BROWSER, running) |
| POST | `/admin/scans/{id}/finish` | — | 200 `Scan` (BROWSER: everything sent) |
| POST | `/admin/scans/{id}/cancel` | — | 200 `Scan` (stops a running scan; found items stay) |
| DELETE | `/admin/scans/{id}` | — | 204 |
| GET | `/admin/scans/{id}/items?classification=&page=0&size=100` | — | 200 `ScanItemPage` (path order; size 1–500) |
| GET | `/admin/scans/{id}/items.csv?classification=` | — | 200 `text/csv` attachment `scan-{id}[-{classification}].csv` |
| POST | `/admin/scans/{id}/import` | `{ itemIds?: [id], all?: true }` | 200 `{ queued, skipped }` (LOCAL, S3) |
| POST | `/admin/scans/{id}/items/{itemId}/upload` | — | 201 `Upload` (BROWSER) |

- **Start**: `targetOwnerId` is who imported items will belong to (404 if unknown). LOCAL `root` is absolute or
  relative to the import root (empty = all of it); outside it → 400 `"Scans can only read below <root>"`; missing →
  400 `"Folder not found on the server: …"`. S3: `bucket` required; the library's own bucket only with a prefix
  outside `originals/` and `derivatives/` (400). BROWSER `root` is the picked folder's name, for display.
- **Walking** (LOCAL, S3) skips hidden files and folders, `@eaDir`, `$RECYCLE.BIN` and S3 folder markers. A file
  with the same path, size and modification time as in an earlier scan of the same folder/bucket reuses that hash
  instead of being read again. A scan running when the server restarts becomes `FAILED`
  (`"The server restarted during the scan; start it again"`).
- **Classification** (first match): `ERROR` (couldn't be read; see `error`), `UNSUPPORTED` (not an accepted photo or
  video extension), `IN_LIBRARY` (same SHA-256 as a library item: `matchedMediaId`), `DUPLICATE_IN_SCAN` (same as
  an earlier file of this scan: `matchedItemId`, `matchedPath`), `TRASHED` (a Google Takeout says it was in the
  trash; not imported), else `NEW`.
- **Browser items**: send `sha256` for photos and videos; omit it for other files (they become UNSUPPORTED) and
  send `error` for files that couldn't be read. Posting to a finished scan → 400 `"This scan has already finished"`.
- **Google Takeout** (LOCAL, BROWSER): the JSON file beside each photo says when and where it was taken. They are read
  first, matched by name (cut-off names, `(1)` copies, `-edited` versions and motion photo videos included, also when
  the export's parts were unpacked into separate folders) and aren't listed as items; other JSON files are
  UNSUPPORTED. A matched item gets `takenAtSource` `TAKEOUT` and, if Google had them, `latitude`, `longitude`,
  `description`; `sensitive` is true for items of the Locked Folder. Importing sets these on the library item. The
  file's own location goes first, and its own date too unless it is more than a day off (corrected in Google Photos).
  Without a JSON file, a file last modified in another year than its folder ("Photos from 2015") is dated 1 January of
  that year (`FOLDER`).
  Browser scans send every `.json` file to `…/sidecars` before the items, and leave the `accepted` ones out of them;
  400 `"Send the JSON files before the photos"` afterwards.
- **Import** (LOCAL, S3; 400 for BROWSER, 400 while running): only NEW items not queued or imported yet count;
  `skipped` = the rest, including items that entered the library meanwhile (they become IN_LIBRARY). Each queued
  item becomes a media item in status `IMPORTING` owned by the target owner, then `PROCESSING` and `READY` like an
  upload; the file's modification time is the capture time when it has no EXIF date. If the file changed since the
  scan, or the copy fails for good, the item is removed again and the scan item gets `importStatus` `FAILED` with
  the reason (e.g. `"The file changed since it was scanned; scan again"`).
- **Dates**: an imported photo or video keeps its own capture date (EXIF, video tags). Without one it gets the item's
  `takenAt`, shown in the report before importing. `takenAtSource`: `FILE_MTIME` (LOCAL, BROWSER: the file's
  last-modified time); for S3, first `MTIME_TAG` (an object tag `modification_time` or `mtime` holding the file's
  original modification time: `2018-12-25 07:10:43` in the household time zone, ISO 8601, or Unix seconds), then
  `FOLDER` (noon of the day in `year=YYYY/month=MM/day=DD/` folders, household time zone), then `STORED` (when the
  object was written to S3). Reading tags needs `s3:GetObjectTagging` on the source bucket; without it tags are
  skipped. Implausible dates (future, before 1826) are dropped.
- **Browser upload**: starts an upload of a NEW item for the target owner (409 if the file is in the library by
  now; 400 `"Only new files are imported"`, `"This file has already been imported"`,
  `"This file is already being imported"`). The admin PUTs the parts and completes it at `/uploads/{mediaId}/complete`
  (admins may complete or abort uploads that belong to a scan). Aborting sets the item back to `importStatus` `NONE`.
- **Delete**: 400 `"Cancel the scan before deleting it"` while running, 400 `"Wait until this scan's imports have
  finished"` while imports are queued. Deleting a scan never touches the library or the source.
- **CSV**: columns `path,size_bytes,last_modified,sha256,classification,matched_media_id,matched_path,import_status,
  imported_media_id,error,matched_in_trash,taken_at,taken_at_source,latitude,longitude,description`; cells starting with `= + - @` are prefixed with `'` so spreadsheets don't run them.

**`Scan`**:

```json
{
  "id": 7, "source": "LOCAL", "root": "/import/old-laptop", "bucket": null, "prefix": null,
  "status": "COMPLETED", "targetOwner": { "id": 2, "displayName": "Alice" },
  "filesFound": 1532, "filesProcessed": 1532, "reading": null,
  "classifications": { "NEW": 410, "IN_LIBRARY": 980, "DUPLICATE_IN_SCAN": 97, "TRASHED": 0, "UNSUPPORTED": 44, "ERROR": 1 },
  "newBytes": 2147483648,
  "imports": { "queued": 0, "uploading": 0, "imported": 410, "withoutPreview": 0, "failed": 0 },
  "error": null, "startedAt": "2026-12-19T14:00:00Z", "finishedAt": "2026-12-19T14:20:31Z"
}
```

`status`: `RUNNING`, `COMPLETED`, `FAILED` (`error` says why), `CANCELLED`. `filesFound` is known once a LOCAL/S3
walk has counted the files; poll while `RUNNING` (`filesProcessed` is saved every 25 files or 5 seconds). Every file
is read in full to hash it, so one large file can hold the count still for minutes: `reading` is the file a running
LOCAL/S3 walk is reading, `{ "path", "bytesRead", "size", "startedAt" }`, else `null`. Cancelling takes effect
within about 5 seconds, also in the middle of a file. `imports`: `queued` items not yet in the library, of which
`uploading` are browser-scan files still being sent; `imported` items in the library, of which `withoutPreview` are
still processing or failed processing (see [Admin jobs](#admin-jobs)); `failed` imports.

**`ScanItemPage`**:

```json
{
  "items": [ {
    "id": 91, "path": "2019/sunset copy.jpg", "sizeBytes": 2483112, "lastModified": "2019-08-01T19:30:00Z",
    "takenAt": "2019-08-01T19:30:00Z", "takenAtSource": "FILE_MTIME",
    "latitude": null, "longitude": null, "description": null, "sensitive": false,
    "sha256": "9f86…", "classification": "DUPLICATE_IN_SCAN", "matchedMediaId": null, "matchedInTrash": false,
    "matchedItemId": 88, "matchedPath": "2019/sunset.jpg",
    "importStatus": "NONE", "importedMediaId": null, "error": null
  } ],
  "page": 0, "size": 100, "totalItems": 97, "totalPages": 1
}
```

`importStatus`: `NONE`, `QUEUED`, `IMPORTED`, `FAILED`. Paths are relative to the scan root (LOCAL, BROWSER) or the
full object key (S3).
