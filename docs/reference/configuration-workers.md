# Configuration: backend workers

> **Status:** current · **Verified:** 9 December 2026 against `application.properties` and
> `application-replay.properties` at `f24a113`

The backend's settings for imports, OpenDota, notifications and the season loader. The other backend settings are in
[Backend: core](configuration-backend.md). Start at [Configuration](configuration.md).

**Secret** marks a value that must never reach the repository or the browser.

## Import worker

What each setting changes is explained in [Import settings](../features/match-import-settings.md).

| Variable | Default | Purpose |
| --- | --- | --- |
| `DOTAOPS_IMPORT_WORKER_ENABLED` | `true` | Runs the worker. `false`: imports stay queued |
| `DOTAOPS_IMPORT_WORKER_POLL_INTERVAL` | `5s` | How often the worker looks for work |
| `DOTAOPS_IMPORT_WORKER_BATCH_SIZE` | `5` | Most imports per look |
| `DOTAOPS_IMPORT_WORKER_LEASE` | `2m` | How long one claim lasts |
| `DOTAOPS_IMPORT_WORKER_MAX_ATTEMPTS` | `5` | Attempts before an import fails for good |
| `DOTAOPS_IMPORT_WORKER_RETRY_BACKOFF` | `30s` | First wait before a retry |
| `DOTAOPS_IMPORT_WORKER_MAX_RETRY_BACKOFF` | `30m` | Longest wait before a retry |
| `DOTAOPS_IMPORT_WORKER_MIN_REQUEST_INTERVAL` | `1s` | Shortest time between two calls to OpenDota |
| `DOTAOPS_IMPORT_PARSE_ENABLED` | `true` | Asks OpenDota to parse a recent game that is not parsed |
| `DOTAOPS_IMPORT_PARSE_REPLAY_WINDOW` | `7d` | Age up to which a parse is requested |
| `DOTAOPS_IMPORT_PARSE_CHECK_INTERVAL` | `1m` | Wait between checks of a requested parse |
| `DOTAOPS_IMPORT_PARSE_MAX_CHECKS` | `10` | Checks before the game is imported unparsed |
| `DOTAOPS_IMPORT_PAYLOAD_SOURCE` | `live` | `live` reads OpenDota; `cache` reads the replay cache |
| `DOTAOPS_IMPORT_RAW_RETENTION` | `full` | `full` stores the raw payload; `stub` stores only where it came from |
| `DOTAOPS_REPLAY_CACHE_DIR` | `../replay-cache` | Folder of the replay cache |
| `DOTAOPS_ANALYTICS_REFRESH_AUTO_AFTER_IMPORT` | `false` | Refreshes the materialized views after each import |

## OpenDota

| Variable | Default | Purpose |
| --- | --- | --- |
| `OPENDOTA_API_BASE_URL` | `https://api.opendota.com/api` | Address of the OpenDota API |
| `OPENDOTA_API_KEY` | empty | **Secret.** Optional key for a higher rate limit |
| `OPENDOTA_CONNECT_TIMEOUT`, `OPENDOTA_READ_TIMEOUT` | `2s`, `5s` | Timeouts of one call |
| `OPENDOTA_RETRY_MAX_ATTEMPTS` | `3` | Tries of one call before the import is retried later |
| `OPENDOTA_RETRY_BACKOFF` | `250ms` | Wait between those tries |
| `DOTAOPS_HERO_BOOTSTRAP_ENABLED` | `true` | Fills the hero list at startup when it is empty or old |
| `DOTAOPS_HERO_BOOTSTRAP_MAX_AGE` | `7d` | Age at which the hero list counts as old |
| `DOTAOPS_CATALOG_BOOTSTRAP_ENABLED` | `true` | Fills the item, ability and patch lists at startup when one is empty or OpenDota has a new patch |

## Notification worker

| Variable | Default | Purpose |
| --- | --- | --- |
| `DOTAOPS_NOTIFICATION_WORKER_ENABLED` | `true` | Runs the worker. `false`: notifications stay queued |
| `DOTAOPS_NOTIFICATION_WORKER_POLL_INTERVAL` | `10s` | How often the worker looks for work |
| `DOTAOPS_NOTIFICATION_WORKER_BATCH_SIZE` | `50` | Most notifications per look |
| `DOTAOPS_NOTIFICATION_WORKER_LEASE` | `2m` | How long one claim lasts |
| `DOTAOPS_NOTIFICATION_WORKER_MAX_ATTEMPTS` | `5` | Attempts before a notification fails for good |
| `DOTAOPS_NOTIFICATION_WORKER_RETRY_BACKOFF` | `1m` | First wait before a retry |
| `DOTAOPS_NOTIFICATION_WORKER_MAX_RETRY_BACKOFF` | `1h` | Longest wait before a retry |
| `DOTAOPS_FRONTEND_BASE_URL` | `http://localhost:3000` | The site that links in a message lead to |

## Email

| Variable | Default | Purpose |
| --- | --- | --- |
| `DOTAOPS_NOTIFICATION_EMAIL_ENABLED` | `false` | Switch of the channel |
| `RESEND_API_KEY` | empty | **Secret.** A sending-only key of Resend |
| `DOTAOPS_NOTIFICATION_EMAIL_FROM` | empty | Sender, for example `DotaOps <onboarding@resend.dev>` |
| `RESEND_API_BASE_URL` | `https://api.resend.com` | Address of the Resend API |
| `RESEND_CONNECT_TIMEOUT`, `RESEND_READ_TIMEOUT` | `2s`, `5s` | Timeouts of one call |

## Discord

| Variable | Default | Purpose |
| --- | --- | --- |
| `DOTAOPS_NOTIFICATION_DISCORD_ENABLED` | `false` | Switch of the channel |
| `DISCORD_BOT_TOKEN` | empty | **Secret.** Token of the bot that sends direct messages |
| `DISCORD_OAUTH_CLIENT_ID` | empty | Client of the Discord application; users link their account through it |
| `DISCORD_OAUTH_CLIENT_SECRET` | empty | **Secret.** Secret of that client |
| `DISCORD_GUILD_ID` | empty | The server that linked users are added to |
| `DISCORD_OAUTH_REDIRECT_URL` | `http://localhost:3000/auth/discord/callback` | The page Discord returns the user to |
| `DISCORD_API_BASE_URL` | `https://discord.com/api/v10` | Address of the Discord API |
| `DISCORD_OAUTH_AUTHORIZE_URL` | `https://discord.com/oauth2/authorize` | Where linking starts |
| `DISCORD_OAUTH_STATE_TTL` | `10m` | How long a started link stays valid |
| `DISCORD_CONNECT_TIMEOUT`, `DISCORD_READ_TIMEOUT` | `2s`, `5s` | Timeouts of one call |

A channel is off unless its switch is `true` and its settings are complete. Details are in
[notifications.md](notifications.md).

## Season loader

Read only with the Spring profile `replay`. That profile also turns both workers and the hero bootstrap off and
reads games from the cache.

| Variable | Default | Purpose |
| --- | --- | --- |
| `DOTAOPS_REPLAY_MANIFEST` | `../tools/replay/manifests/2026.json` | The list of tournaments and games to load |
| `DOTAOPS_REPLAY_LEAGUES` | empty | Loads only these leagues. Empty: all |
| `DOTAOPS_REPLAY_ORGANIZER_PROFILE_ID` | empty | The profile that will own the loaded tournaments |
| `DOTAOPS_REPLAY_REIMPORT` | `false` | Imports again games that are already loaded |
| `DOTAOPS_REPLAY_ALLOW_REMOTE_DATABASE` | `false` | Allows a database that is not on this computer |

## Where to look

| What | Where |
| --- | --- |
| The source of this page | `backend/src/main/resources/application.properties`, `application-replay.properties` |
| How the import worker behaves | [Match import](../features/match-import.md) |
| How notifications are delivered | [Notifications](../features/notifications.md) |
| Loading the season | [tools/replay/README.md](../../tools/replay/README.md) |
