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

For Render's Docker deployment, set the service's root directory to `backend` and use this directory's `Dockerfile`. Keep the existing MongoDB and JWT environment configuration unchanged. No new environment variables, production database changes or frontend download are required by this build setup.

If deploying the combined application from the repository root instead, use the parent `Dockerfile`; it builds the frontend separately, embeds its static distribution, and builds the Java-only backend using the committed game content.