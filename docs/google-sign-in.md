# Google sign-in

Users can sign in with their Google account instead of (or as well as) a password. There is still no public
sign-up: **an admin must create the user first**, with the email of their Google account. The first time that
person clicks "Sign in with Google", their Google account is linked to the user and they get the same access token
and refresh cookie as a password login.

```
Angular ──(button)──▶ Google ──ID token──▶ Angular ──POST /api/v1/auth/google {idToken}──▶ API
                                                         ◀── accessToken + refresh cookie ──
```

The backend verifies the ID token's signature against Google's public keys, that it was issued by Google, that it
was issued **for our client ID**, that it hasn't expired, and that the email is verified. No client secret is
involved anywhere.

## 1. Create the OAuth client ID (Google Cloud Console)

Google moves these screens around occasionally; the labels below are current as of late 2025 (the "Google Auth
Platform" section, formerly "OAuth consent screen").

1. Go to <https://console.cloud.google.com/> and sign in with the Google account that should own the app.
2. **Create a project**: project picker (top bar) → **New project** → name it, e.g. `photo-album` → **Create**, then
   make sure it's selected in the project picker.
3. Open **APIs & Services → OAuth consent screen** (it opens **Google Auth Platform**) → **Get started**:
   - **App information**: app name (shown on Google's sign-in prompt, e.g. "Photo album") and a support email.
   - **Audience**: **External** (unless you have a Google Workspace organization and only its users sign in).
   - **Contact information**: your email. Accept the policy → **Create**.
4. **Audience** (left menu): while the app's publishing status is **Testing**, only listed test users can sign in.
   Click **Add users** and add every Google account that will use the app (up to 100). Alternatively click
   **Publish app** — the app only asks for the basic `openid`, `email` and `profile` scopes, which don't need
   Google's verification. Either way, our own server still only lets in emails an admin has added.
5. **Clients** (left menu) → **Create client**:
   - **Application type**: **Web application**
   - **Name**: e.g. `photo-album-web`
   - **Authorized JavaScript origins**: the origins the Angular app is served from. For local development add both
     `http://localhost:4200` **and** `http://localhost` (Google requires the port-less one for local testing).
     Add your real domain later, e.g. `https://photos.example.com`.
   - **Authorized redirect URIs**: leave empty (the button flow doesn't redirect).
   - **Create**.
6. Copy the **Client ID** (it ends in `.apps.googleusercontent.com`). It isn't a secret — it's embedded in the
   frontend. A **client secret** is also shown: you don't need it; don't put it in the app or the repo.

Origin changes can take a few minutes (occasionally longer) to take effect.

## 2. Configure the backend

Set the client ID in the service's `.env` (used by the VS Code launch configurations):

```
APP_GOOGLE_CLIENT_ID=1234567890-abc123.apps.googleusercontent.com
```

It maps to `app.security.google.client-id`. While it's empty, `POST /api/v1/auth/google` answers 400 "Google
sign-in is not configured on this server" and everything else works as before.

## 3. Let a person in

As an admin, create the user with the email of their Google account. The password is optional — leave it out for
a Google-only user:

```http
POST /api/v1/admin/users
{ "email": "pat@gmail.com", "displayName": "Pat", "role": "USER" }
```

Existing password users can also sign in with Google if their email matches; their account gets linked on the
first Google sign-in and both methods keep working. `GET /api/v1/admin/users` shows `passwordLogin` and
`googleLinked` for each user.

## 4. Frontend (Angular)

Load Google Identity Services once, e.g. in `index.html`:

```html
<script src="https://accounts.google.com/gsi/client" async defer></script>
```

Render the button and send the returned credential (the ID token) to the API:

```ts
declare const google: any;

ngAfterViewInit(): void {
  google.accounts.id.initialize({
    client_id: environment.googleClientId,         // same Client ID as APP_GOOGLE_CLIENT_ID
    callback: (response: { credential: string }) => this.ngZone.run(() =>
      this.http.post<AccessTokenResponse>('/api/v1/auth/google',
          { idToken: response.credential },
          { withCredentials: true })              // so the browser stores the refresh cookie
        .subscribe({ next: tokens => this.auth.setSession(tokens),
                     error: err => this.showError(err.error?.message) })),
  });
  google.accounts.id.renderButton(this.googleButton.nativeElement, { theme: 'outline', size: 'large' });
}
```

The response is identical to `POST /api/v1/auth/login`, so the rest of the session handling (Bearer header,
`/auth/refresh`, `/auth/logout`) is unchanged.

## Responses

| Situation | Status | Message |
|---|---|---|
| Signed in | 200 | access token + refresh cookie |
| Token invalid, expired, or for another app | 401 | `Invalid Google ID token` |
| Google email not verified | 401 | `The Google account's email address is not verified` |
| Email already linked to a *different* Google account | 401 | `This email is linked to a different Google account` |
| No user with that email | 403 | `No account exists for <email>. Ask an administrator to add you.` |
| User disabled | 403 | `This account is disabled` |
| `APP_GOOGLE_CLIENT_ID` not set | 400 | `Google sign-in is not configured on this server` |

A user is matched by their Google account ID first and by email only on the first sign-in, so if a Google account
later changes its email the link still works, and a recycled email can't take over an already-linked user.

## Troubleshooting

- **"The given origin is not allowed for the given client ID"** in the browser console: the page's exact origin
  (scheme + host + port) isn't in **Authorized JavaScript origins**, or the change hasn't propagated yet.
- **"Access blocked: app has not completed verification" / "not a test user"**: the app is in Testing and that
  Google account isn't listed under **Audience → Test users**.
- **401 `Invalid Google ID token`** with a real token: `APP_GOOGLE_CLIENT_ID` doesn't match the client ID the
  frontend used, or the server can't reach `https://www.googleapis.com/oauth2/v3/certs` to fetch Google's keys.
