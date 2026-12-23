# Backend build and deployment

The backend runs Spring Boot on Java 21 and uses MongoDB. Its Docker image can be built with the backend directory as the complete Docker build context; it does not fetch or require a sibling frontend checkout.

## Shared game validation resources

Simulation and mission validation run in typed Java services. The backend packages only the component catalog JSON under `src/main/resources/game-engine` and has no GraalJS or Node.js runtime dependency. A combined deployment may package the built frontend assets as static files for serving the UI; the backend does not execute those assets for validation.

| Resource | Backend use |
| --- | --- |
| `game/catalog.json` | Seed the component catalog used by Java validators. |

Campaign content is stored in MongoDB collection `game_campaign` as one active document with a monotonically increasing revision. Java recalculates circuit behavior, applies declarative level rules, and validates home scenarios; the frontend calls `POST /api/game/validate` for explicit Check actions. `frontend/src/game/campaign.json` is an explicit import/export fixture for the admin editor, not a backend runtime or startup-seed dependency. Existing `game_levels` documents, progress, and saved designs are left untouched.

Every new campaign mission contains three localized activities: `connect`, `repair`, and `calculate`. `POST /api/game/validate` validates an individual stage, while final `POST /api/game/results` requires unique evidence for all three and rechecks the build circuit, a server-verified mission-breaking repair challenge, and the published answer/tolerance before awarding completion. The request does not accept client-computed stars or XP. The campaign authoring helper `frontend/scripts/update-mission-activities.mjs` regenerates the JSON activity content; after changes, import and publish the reviewed campaign through `/admin`.

After changing the component catalog, run from `frontend`:

```sh
npm run sync:backend-engine
npm run check:backend-engine
```

Commit the updated catalog resource with the frontend changes. When the sibling frontend exists, Gradle rejects stale catalog data. A backend-only checkout uses the committed catalog snapshot. Campaign edits are published from `/admin` and do not require a frontend rebuild.

## Campaign administration and first administrator

There is no public admin registration and no role field is accepted as a way to grant privileges. Register normally in the application and verify the account's email first. Then, as the deployment operator, temporarily set `BOOTSTRAP_ADMIN_EMAIL` in the **backend** environment to that exact verified email address and restart the backend. On startup, the backend finds that account and adds the persisted `ADMIN` role; it fails closed if the account is missing or unverified. Immediately remove `BOOTSTRAP_ADMIN_EMAIL` and restart again. The role remains on the account. Repeat the operator-only procedure to promote another verified user; there is no public role-promotion endpoint.

Sign in with the promoted account and open `https://your-game.example/admin`. On a fresh database, choose the approved `campaign.json` file from `frontend/src/game/campaign.json` as a draft. The editor has searchable chapter/mission navigation, localized content, hints and activity forms, a visual starter circuit/home editor, structured completion rules and a student preview. JSON import/export remains under Advanced. `POST /api/admin/campaign/preview` validates the selected draft activity with the Java campaign/simulation engine and does not publish content or persist progress. Server validation rejects malformed content before any write. Publishing uses an expected revision; concurrent or stale edits receive `409 Conflict` and cannot overwrite a newer publication. The active campaign is then served at `GET /api/game/content`; the browser caches validated publications for offline fallback. If no version has been published, that route returns `503 CAMPAIGN_NOT_PUBLISHED`, and the game displays a retry message rather than silently using bundled content.

Every `/api/admin/**` request is protected by Spring route authorization and controller method authorization. The JWT filter loads the user's verified account and current roles from MongoDB for each request; roles in client payloads or stale token claims are never trusted. Requests without the stored `ADMIN` role are rejected with `403` (or `401` if unauthenticated). Public registration always creates a `USER` account.

## Local backend build

From this directory:

```sh
./gradlew bootJar
docker build -t electrician-backend .
```

For Render's Docker deployment, set the service's root directory to `backend` and use this directory's `Dockerfile`. Existing accounts are not deleted; accounts without confirmed email can use the public email-attach endpoint to add one after authenticating with their username and password.

If deploying the combined application from the repository root instead, use the parent `Dockerfile`; it builds the frontend separately, embeds its static distribution, and builds the Java-only backend using the committed catalog resource. The first campaign still must be explicitly published from `/admin`.

## Email verification and guest trial

Registration creates a pending account and does not issue a JWT. Confirmation tokens are random, single-use, expire after 30 minutes, and are stored only as SHA-256 hashes. `POST /api/auth/verify` consumes the token. `POST /api/auth/verification/resend` requires the account password and enforces a one-minute cooldown. Existing unverified accounts without an email can use `POST /api/auth/email/attach` with their username, password and email; an existing address cannot be replaced. The JWT filter also checks current verification state, so tokens issued before email confirmation do not grant protected API access.

The public `POST /api/game/validate` allows unauthenticated checks only for missions 1–5. Mission 6 and later, saved cloud features, laboratory, smart-home construction and advanced experiments require a verified account. The frontend keeps guest progress and drafts locally during registration and merges them after the learner signs in.

Configure Resend and the public frontend link using environment variables; keep the API key only in the backend environment and never commit it:

| Variable | Required | Purpose |
| --- | --- | --- |
| `RESEND_API_KEY` | Yes for email delivery | Private Resend API key |
| `EMAIL_FROM` | Yes for email delivery | Sender address verified with Resend, e.g. `no-reply@edubasic.app` |
| `APP_PUBLIC_URL` | Yes outside local dev | Public frontend origin used in confirmation links |
| `BOOTSTRAP_ADMIN_EMAIL` | Temporary, operator-only | Verified existing account to promote to `ADMIN`; remove immediately after the restart |

The backend sends transactional messages to Resend's HTTPS API with 5-second connection/read timeouts. In Render, add these values to the backend service's Environment settings and redeploy; do not put `RESEND_API_KEY` in frontend variables. Verify the sender domain and address in Resend before sending. Without a configured API key and sender, or if Resend rejects the request, the backend leaves accounts pending and reports that it could not send mail; it never auto-verifies. The default local public URL is `http://localhost:5173`. Local mock-server checks do not prove inbox delivery; live delivery requires provider credentials and was not performed here.

## Login timing diagnostics

Each `POST /api/auth/login` request writes one INFO log entry beginning with `login_timing`. It contains a server-generated request ID, HTTP status, safe outcome code, total application time, time before the controller, controller time, user lookup, password comparison, email-verification state check, token creation, and JVM uptime. It does not log the username, email, password, token, request body, or exception detail. The response includes `X-Request-ID` and `Server-Timing`; both headers are exposed to browser JavaScript by CORS.

To investigate a slow login, compare the browser Network request duration with its `Server-Timing` response header, then search the Render backend logs for the matching `login_timing request_id=...`. A large `user_lookup_ms` suggests MongoDB latency; a large `password_check_ms` is password-hash work; a large `pre_controller_ms` includes security filters (including a database lookup if the request supplied an existing bearer token). If the browser duration is much larger than `total_ms`, the time is outside the servlet application, such as connection/proxy delay or instance startup. `uptime_ms` helps identify a recently started JVM but is not by itself proof of a cold-start cause.