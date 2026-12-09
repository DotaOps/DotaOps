# Configuration: backend core

> **Status:** current · **Verified:** 9 December 2026 against `application.properties` at `f24a113`

The backend's settings for the server, the database, sign-in, images, limits and monitoring. The workers have
[their own list](configuration-workers.md). Start at [Configuration](configuration.md).

**Secret** marks a value that must never reach the repository or the browser. A default of "empty" means the
feature is off or the value is derived.

## Server and limits

| Variable | Default | Purpose |
| --- | --- | --- |
| `SERVER_PORT` | `8080` | Port of the API |
| `CORS_ALLOWED_ORIGIN_PATTERNS` | `http://localhost:3000,http://127.0.0.1:3000` | Sites whose pages may call the API |
| `DOTAOPS_PUBLIC_API_REQUESTS_PER_MINUTE` | `600` | Limit per client address on `/api/public/**`; above it the answer is 429 |
| `DOTAOPS_RATE_LIMIT_STORE` | `postgres` | Where the counters live: `postgres` (shared by all instances) or `memory` |
| `DOTAOPS_TRUSTED_PROXIES` | `127.0.0.0/8,::1` | Proxies whose `X-Forwarded-For` names the client |
| `DOTAOPS_PROXY_KEY` | empty | **Secret.** Lets a frontend server without a fixed address name the visitor. Same value on the frontend |
| `DOTAOPS_OPENAPI_ENABLED` | `false` | Serves the OpenAPI document at `/v3/api-docs` |

## Database

| Variable | Default | Purpose |
| --- | --- | --- |
| `SUPABASE_DB_URL` | `jdbc:postgresql://127.0.0.1:54322/postgres` | JDBC address. The default is the local stack |
| `SUPABASE_DB_USER` | `postgres` | Database user |
| `SUPABASE_DB_PASSWORD` | `postgres` | **Secret** on a hosted database |
| `SPRING_FLYWAY_ENABLED` | `true` | Runs the migrations at startup |
| `DB_POOL_MAX_SIZE` | `10` | Most connections in the pool |
| `DB_POOL_MIN_IDLE` | `4` | Connections kept open while idle |
| `DB_POOL_CONNECTION_TIMEOUT_MS` | `30000` | How long a request waits for a connection |
| `DB_POOL_IDLE_TIMEOUT_MS` | `300000` | When an idle connection is closed |
| `DB_POOL_MAX_LIFETIME_MS` | `600000` | When a connection is replaced |
| `DB_POOL_KEEPALIVE_MS` | `30000` | How often an idle connection is pinged |

`.env.example` proposes a smaller pool (3 and 0) for a hosted database with few connections.

## Sign-in with Supabase

The backend checks each bearer token. It needs a key and an issuer; both can be derived from the project address.

| Variable | Default | Purpose |
| --- | --- | --- |
| `NEXT_PUBLIC_SUPABASE_URL` | empty | Project address. The issuer and the key address are derived from it |
| `SUPABASE_JWT_ISSUER` | empty | Expected issuer. Empty: the project address plus `/auth/v1` |
| `SUPABASE_JWKS_URI` | empty | Address of the public keys. Empty: the issuer plus `/.well-known/jwks.json` |
| `SUPABASE_JWT_SECRET` | empty | **Secret.** Shared key, for projects that sign tokens with one |
| `SUPABASE_JWT_AUDIENCE` | `authenticated` | Expected audience |

## Sign-in with Steam

| Variable | Default | Purpose |
| --- | --- | --- |
| `STEAM_OPENID_ENDPOINT` | Steam's OpenID address | Where the login starts and is verified |
| `STEAM_OPENID_REALM` | `http://localhost:3000` | The site Steam shows to the user |
| `STEAM_OPENID_RETURN_URL` | `http://localhost:3000/api/steam/callback` | Where Steam sends the user back |
| `FRONTEND_AUTH_REDIRECT_URL` | `http://localhost:3000/profile` | The page that opens after the login |
| `STEAM_OPENID_STATE_TTL` | `10m` | How long a started login stays valid |
| `STEAM_WEB_API_KEY` | empty | **Secret.** Reads the Steam name and avatar |
| `STEAM_PLAYER_SUMMARIES_URL` | Steam's Web API address | Where the name and avatar come from |
| `STEAM_CONNECT_TIMEOUT`, `STEAM_READ_TIMEOUT` | `2s`, `5s` | Timeouts of calls to Steam |
| `STEAM_SESSION_JWT_SECRET` | empty | **Secret.** Signs the session cookie |
| `STEAM_SESSION_JWT_ISSUER` | `dotaops-backend` | Issuer written into the session |
| `STEAM_SESSION_JWT_AUDIENCE` | `dotaops-steam-session` | Audience written into the session |
| `STEAM_SESSION_TTL` | `7d` | How long a session lasts |
| `STEAM_SESSION_COOKIE_NAME` | `dotaops_steam_session` | Cookie name. Same value on the frontend |
| `STEAM_SESSION_COOKIE_PATH` | `/` | Cookie path |
| `STEAM_SESSION_COOKIE_DOMAIN` | empty | Cookie domain |
| `STEAM_SESSION_COOKIE_SECURE` | `false` | `true` on https |
| `STEAM_SESSION_COOKIE_SAME_SITE` | `Lax` | Cookie `SameSite` rule |

On an https site the backend refuses to start when the session secret is shorter than 32 bytes or equal to
`SUPABASE_JWT_SECRET` (`SteamSessionSettingsCheck`).

## Images

| Variable | Default | Purpose |
| --- | --- | --- |
| `SUPABASE_SERVICE_ROLE_KEY` | empty | **Secret.** The backend's key for Supabase Storage |
| `DOTAOPS_AVATARS_BUCKET` | `avatars` | Bucket of profile pictures |
| `DOTAOPS_TEAM_ASSETS_BUCKET` | `team-assets` | Bucket of team logos and banners |
| `DOTAOPS_IMAGES_BUCKET` | `dotaops-images` | Bucket of tournament images |
| `DOTAOPS_STORAGE_CLEANUP_ENABLED` | `true` | Deletes uploads that nothing references |
| `DOTAOPS_STORAGE_CLEANUP_INTERVAL` | `1h` | How often the cleanup runs |
| `DOTAOPS_STORAGE_CLEANUP_GRACE` | `24h` | Age below which an upload is left alone |
| `DOTAOPS_STORAGE_CLEANUP_BATCH_SIZE` | `200` | Most objects per run |

## Monitoring

| Variable | Default | Purpose |
| --- | --- | --- |
| `DOTAOPS_METRICS_SCRAPE_TOKEN` | empty | **Secret.** Bearer token for `/actuator/prometheus`. Empty: the endpoint is closed |
| `DOTAOPS_QUEUE_SNAPSHOT_TTL` | `15s` | How long the queue gauges reuse one database reading |
| `DOTAOPS_LOG_FORMAT` | empty | `ecs` for JSON logs; the Docker image sets it. Empty: readable lines |

## Where to look

| What | Where |
| --- | --- |
| The source of this page | `backend/src/main/resources/application.properties` |
| How the two sign-in paths work | [Authentication](../architecture/authentication.md) |
| Image uploads | [Image uploads](../features/image-uploads.md) |
| Logs, health and metrics | [observability.md](../observability.md) |
