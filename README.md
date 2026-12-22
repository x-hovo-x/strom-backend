# Backend build and deployment

The backend runs Spring Boot on Java 21 and uses MongoDB. Its Docker image can be built with the backend directory as the complete Docker build context; it does not fetch or require a sibling frontend checkout.

## Shared game validation resources

Simulation and mission validation run in typed Java services. The backend packages only campaign and catalog JSON content under `src/main/resources/game-engine` and has no GraalJS or Node.js runtime dependency. A combined deployment may package the built frontend assets as static files for serving the UI; the backend does not execute those assets for validation.

| Resource | Backend use |
| --- | --- |
| `game/campaign.json`, `game/catalog.json` | Serve and seed campaign, component, and validation-rule data used by Java validators. |
| `game/campaign.v1.json`, `game/learning-hints.json`, `game/content-review.json` | Guarded, additive updates for existing bundled database content. |

The campaign and catalog JSON remain shared data, not executable logic. Java recalculates circuit behavior, applies declarative level rules, and validates home scenarios; the frontend calls `POST /api/game/validate` for explicit Check actions.

After changing campaign, catalog, or guarded migration JSON in the frontend, run from `frontend`:

```sh
npm run sync:backend-engine
npm run check:backend-engine
```

Commit the updated JSON resources with the frontend changes. When the sibling frontend exists, Gradle rejects stale content. A backend-only checkout uses the committed JSON snapshots.

## Local backend build

From this directory:

```sh
./gradlew bootJar
docker build -t electrician-backend .
```

For Render's Docker deployment, set the service's root directory to `backend` and use this directory's `Dockerfile`. Existing accounts are not deleted; accounts without confirmed email can use the public email-attach endpoint to add one after authenticating with their username and password.

If deploying the combined application from the repository root instead, use the parent `Dockerfile`; it builds the frontend separately, embeds its static distribution, and builds the Java-only backend using the committed game content.

## Email verification and guest trial

Registration creates a pending account and does not issue a JWT. Confirmation tokens are random, single-use, expire after 30 minutes, and are stored only as SHA-256 hashes. `POST /api/auth/verify` consumes the token. `POST /api/auth/verification/resend` requires the account password and enforces a one-minute cooldown. Existing unverified accounts without an email can use `POST /api/auth/email/attach` with their username, password and email; an existing address cannot be replaced. The JWT filter also checks current verification state, so tokens issued before email confirmation do not grant protected API access.

The public `POST /api/game/validate` allows unauthenticated checks only for missions 1–5. Mission 6 and later, saved cloud features, laboratory, smart-home construction and advanced experiments require a verified account. The frontend keeps guest progress and drafts locally during registration and merges them after the learner signs in.

Configure outbound SMTP and the public frontend link using environment variables; never commit mail credentials:

| Variable | Required | Purpose |
| --- | --- | --- |
| `SMTP_HOST` | Yes for email delivery | SMTP server hostname |
| `SMTP_PORT` | Usually `587` | SMTP server port |
| `SMTP_USERNAME` | Provider-dependent | SMTP login |
| `SMTP_PASSWORD` | Provider-dependent | SMTP password or app password |
| `EMAIL_FROM` | Yes for email delivery | Verified sender address |
| `APP_PUBLIC_URL` | Yes outside local dev | Public frontend origin used in confirmation links |

SMTP has 5-second connection/read/write timeouts and STARTTLS configuration. Without a configured sender/SMTP transport, the backend leaves accounts pending and reports that it could not send mail; it never auto-verifies. The default local public URL is `http://localhost:5173`. Live delivery requires provider credentials and was not verified as part of local code checks.