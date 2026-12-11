# Notifications

Two parts. The [inbox](#inbox-36-implementiraj-notification-inbox-in-admin-diagnostiko) is what a signed-in user
reads in the app. [Email and Discord delivery](#email-and-discord-delivery-37-implementiraj-email-in-discord-notification-providerja)
sends the same events outside it.

A notification is a row of `notification_outbox`, one per recipient and channel (`in_app`, `email`, `discord`).
`NotificationOutboxService` writes the rows for a team application (to the tournament organizer), its approval or
rejection (to the team captain), a scheduled match (to both captains) and a linked Discord account (to that user, on
Discord only), inside the transaction of the event. `NotificationOutboxWorker` delivers them.

## Inbox (36. Implementiraj Notification Inbox in admin diagnostiko)

The player half of the issue: the signed-in user's in-app notifications, an unread count in the header and read
markers that the backend keeps. The admin half (outbox diagnostics and requeue) is not built yet; see
[open-issues-plan.md](../plans/open-issues-plan.md).

The inbox lists the rows with `channel = 'in_app'`. Email and Discord rows of the same event are never listed here.

Code: `NotificationController`, `NotificationService`, `NotificationOutboxRepository` (`findInAppPage`, `countInApp`),
`NotificationInboxItem`. Frontend: `lib/notification-*.ts`, `components/notifications/`, the page `/obvestila`.

### Access

Every route is under `/api/me/notifications`, needs a signed-in user (`401` without one) and reads only rows whose
`recipient_profile_id` is the caller's profile. Another user's notification, or a row of another channel, is `404` on
`POST /{id}/read` and is never counted or listed. Read markers are audited ([audit-log.md](audit-log.md)).

### Routes

| Route | Answer |
| --- | --- |
| `GET /inbox?page=0&size=20` | One page, newest first (`created_at desc, id desc`): `{items, page, unreadCount}`. `page` is the project's `PageMeta` (`page`, `size`, `totalElements`, `totalPages`, `hasNext`, `hasPrevious`). `size` is 1 to 50 (default 20) and `page` from 0; anything else is `400`. A page past the end is empty. `unreadCount` counts all pages. The count and the page are read in one snapshot. |
| `GET /unread-count` | `{unreadCount}`, for the header. |
| `POST /{id}/read` | The notification with `readAt`. Reading it again keeps the first time. |
| `POST /read-all` | `{updatedCount}`: how many were unread. |
| `GET /?limit=50` | The older list (newest 50, at most 100), kept for older clients. |

An inbox item is `{id, type, title, message, readAt, createdAt, target}`. `type` is one of `system`,
`team_application_submitted`, `team_application_approved`, `team_application_rejected`, `match_scheduled`.
`target` is `{tournamentId, tournamentSlug, matchId}`, each `null` when the notification has none; it is read from
the payload, and a value that is not a UUID or a valid slug is `null`. The payload itself, the channel and the delivery
fields are not in the inbox: the security model (§11.2) gives the recipient only the subject, message, status and read
marker. The older list and the `POST /{id}/read` answer still carry the whole `NotificationResponse`, payload included;
the payload holds only ids and names of the user's own tournament and team.

### Frontend

- The bell beside the profile in the header shows the unread count (none at 0, at most "99+") and opens
  `/obvestila`. It reads `/unread-count` when the header mounts, and again on navigation or when the tab becomes
  visible if the last read is older than 30 seconds. There is no polling.
- `/obvestila` lists 20 a page with Previous and Next, and has loading, empty and error (with Try again) states. Each
  unread row has Mark read; the page has Mark all read. The links go to the organizer's registrations of the
  tournament (a new application), or to the tournament page (a decision or a scheduled match). Following the link of
  an unread notification marks it read.
- The badge and the page share the count (`lib/notification-unread.ts`), so a read marker on the page updates the
  badge at once. After a reload both are read again from the backend.

### Tests

- `NotificationInboxIntegrationTest` (Postgres): paging and order, the unread count, another user's rows neither
  listed nor readable, an email row left out, read and read-all on the next request and only on the caller's rows, `401`
  signed out, no payload in the inbox.
- `NotificationServiceTest`, `NotificationControllerTest`, `NotificationInboxItemTest` (paging rules, validation, the
  target from the payload).
- Frontend `notifications.test.ts` (parser, links, badge, times) and Cypress `player-notifications.cy.ts` (badge,
  paging, read and read-all across a reload, empty and error states, the real inbox); `/obvestila` is in
  `protected-routes.cy.ts`.

## Email and Discord delivery (37. Implementiraj email in Discord notification providerja)

Email goes through Resend's HTTP API. Discord notifications are direct messages from the DotaOps bot to users who
linked their Discord account on the profile page; nothing is posted to a shared channel. Both channels are off until
they are switched on with their keys ([settings](#settings)). No migration: `profile_external_accounts` already allowed
the provider `discord`, and the link state is signed, not stored.

Code: `NotificationOutboxService` (fan-out), `NotificationOutboxProcessor`, `EmailNotificationDeliveryProvider`,
`DiscordNotificationDeliveryProvider`, `DiscordApiClient`, `NotificationMessageComposer`,
`NotificationRecipientRepository`, `DiscordLinkService`, `DiscordLinkState`, `DiscordAccountRepository`,
`DiscordLinkController`, `NotificationChannelSettingsCheck`, `NotificationChannelProperties`. Frontend:
`lib/discord-link*.ts`, `components/profile/discord-connection.tsx`, `discord-callback.tsx`, `test-notification.tsx`,
the page `/auth/discord/callback`.

### What is queued

For each event the service writes the `in_app` row as before, and also:

- an `email` row, when the email channel is on and the recipient's auth user has an email address. A profile that
  signs in only with Steam has no auth user and gets none;
- a `discord` row, when the Discord channel is on and the recipient has linked a Discord account.

A channel that is off, or a recipient it cannot reach, gets no row, so nothing waits in the queue only to fail. The
rows of one event share its `event_key`; the unique index on recipient, channel and event key keeps a repeated event
(a retried request) to one row per channel.

The address and the Discord id are read from `auth.users` and `profile_external_accounts` when the row is queued and
again when it is sent. They are never copied into the row: its recipient can read the payload, and the audit log
copies the row.

### Messages

`NotificationMessageComposer` builds both from the row's title, message and payload.

- **Email:** subject `DotaOps: <title>`, a text body and an HTML body, and one link.
- **Discord:** one embed with the title, the message and the link, sent with `allowed_mentions: {parse: []}`, so no
  text in it can mention anyone.

The link starts with `DOTAOPS_FRONTEND_BASE_URL`: a new application leads to the organizer's registrations of the
tournament, a decision or a scheduled match to the tournament page, anything else to `/obvestila`. Text that users
wrote (team and tournament names) is escaped: HTML in the email body, control characters in the subject, markdown
and mentions in Discord. Titles and bodies are cut to the providers' limits.

### Sending

The worker claims due rows (`for update skip locked`, a lease and a claim token, as for in-app rows) and hands each to
the provider of its channel. A row is `delivered` only after the provider answered 2xx.

- **Email:** `POST {RESEND_API_BASE_URL}/emails` with the key as a bearer token and the row's id as
  `Idempotency-Key`. Resend keeps a key for 24 hours and answers a repeat with the first result.
- **Discord:** `POST /users/@me/channels` opens the direct message channel, then `POST /channels/{id}/messages` posts
  the embed with the row's id as `nonce` (its 16 bytes in URL-safe Base64, 22 characters) and `enforce_nonce: true`.
  Discord answers a repeat within a few minutes with the first message.

So a retry after an answer that never arrived does not send a second message inside those windows.

| The provider answers | The row |
| --- | --- |
| 2xx | `delivered` |
| 429; Discord code 40003 (opening direct messages too fast) | retried, not before the provider's `Retry-After` or `retry_after` |
| 5xx, a timeout, no connection, an answer that cannot be read | retried |
| 401, or Resend's `missing_api_key`, `invalid_api_key`, `restricted_api_key` | retried: a wrong key fails every row alike, and the retries give time to fix it |
| Resend 409 `concurrent_idempotent_requests` | retried |
| Discord 50007 (the user takes no direct messages from the bot), 50278 (no shared server), 10013 (unknown account) | `failed` at once |
| any other 4xx (for example Resend's 403 when the test sender writes to an address that is not the account's own) | `failed` at once |
| the channel is off or lacks its key; the recipient has no address or no linked account | `failed` at once, never `delivered` |

A retried row waits the worker's backoff (1 minute, doubling to at most 1 hour), or the provider's wait when that is
longer, and is `failed` for good after `DOTAOPS_NOTIFICATION_WORKER_MAX_ATTEMPTS` attempts (5).

`last_error` and the log hold only sentences the code writes, with an HTTP status and the provider's error name or
code: never an address, a Discord id, a key, a token or the provider's answer. An exception the providers did not
foresee is stored as `Unexpected delivery error (<class name>).`

A provider call takes at most its connect and read timeouts (2 and 5 seconds). A run stops sending once three
quarters of the lease (2 minutes) are gone and puts the rows it did not reach back in the queue without counting an
attempt, so another backend on the same database cannot reclaim a row in the middle of a run and send it a second
time. `POST /api/admin/notifications/outbox/process` reports those rows as `deferredCount`.

### Linking a Discord account

Routes under `/api/me/discord`, all for the signed-in user's own profile (`401` without one):

| Route | Answer |
| --- | --- |
| `GET /` | `{available, linked, displayName, linkedAt}`. `available` is false when Discord is not set up on this backend. |
| `POST /link` | `{authorizationUrl}`: Discord's consent page with the scopes `identify` and `guilds.join` and a `state`. |
| `POST /link/complete` with `{code, state}` | The status after linking. |
| `DELETE /` | The status after the link is removed. Removing a link that does not exist is not an error. |

The flow:

1. Connect Discord on the profile page calls `POST /link` and sends the browser to Discord.
2. Discord returns the user to the frontend page `/auth/discord/callback` (`DISCORD_OAUTH_REDIRECT_URL`) with a
   `code` and the `state`. The page posts both to `POST /link/complete` and removes them from the address bar.
3. The backend checks the state, exchanges the code, reads the account with `GET /users/@me`, adds the user to the
   DotaOps server (`PUT /guilds/{id}/members/{user}`; the bot can only message people it shares a server with) and
   saves the Discord id and display name in `profile_external_accounts`. The user's access token is used for these
   calls and then dropped; it is never stored.
4. In the same transaction as the saved link, the backend queues a welcome direct message: a `system` row on the
   `discord` channel only, titled "Discord connected". The worker sends it like any other row, so the user sees at once
   that the bot can reach them. The calls to Discord happen before that transaction opens, so no database connection
   waits on Discord. A link that is refused (another profile's account, Discord down) queues nothing. Each completed
   link is its own event (`discord_linked:at:<time>`), so linking again, even the same account, sends another message.
   The row's key and payload carry no Discord id.

The `state` holds the profile id, an expiry (`DISCORD_OAUTH_STATE_TTL`, 10 minutes) and a random part, signed with
HMAC-SHA256 under a key derived from the OAuth client secret. Completing is an authenticated call, and the state must
name the caller's profile, so a link that someone else started cannot be finished in this user's session. Nothing is
stored for it.

| Case | Answer |
| --- | --- |
| The state is missing, expired, changed or from another profile; Discord refuses the code | `400` |
| The Discord account is linked to another profile | `409` |
| The account is in as many servers as Discord allows, or is banned from the DotaOps server | `400` |
| Discord is down, rate limits, or the bot cannot add the user (not in the server, or without Create Invite) | `503` |
| Discord is not set up on this backend | `503` |
| More than 10 starts and completions in 10 minutes by one user | `429` |

Linking another account replaces the first. After a link is removed, rows already queued for it fail with "The
recipient has no linked Discord account." and new events queue no Discord row. The backend never returns the Discord
id or a token; the profile page shows only the display name.

### Test notification

`POST /api/admin/notifications/test` (admin only) queues a system notification, "Test notification", for the admin who
called it, on every channel that reaches them, and answers `{channels}` with the channels that got a row. Every call
is a new event. An admin sees it as Send test in the Connections of the profile page.

### Settings

A channel is on only when its switch is `true` and its keys are present. At startup `NotificationChannelSettingsCheck`
logs one line with the state of email, Discord messages and Discord linking, and a warning for each switch that is on
without its keys. It does not call the providers: a wrong key shows up as retried rows with "rejected the API key" or
"rejected the bot token" in `last_error`.

| Variable | Default | Meaning |
| --- | --- | --- |
| `DOTAOPS_FRONTEND_BASE_URL` | `http://localhost:3000` | The site the links in a message lead to. |
| `DOTAOPS_NOTIFICATION_EMAIL_ENABLED` | `false` | The email switch. |
| `RESEND_API_KEY` | none | A sending-only Resend key. |
| `DOTAOPS_NOTIFICATION_EMAIL_FROM` | none | The sender, for example `DotaOps <onboarding@resend.dev>`. |
| `DOTAOPS_NOTIFICATION_DISCORD_ENABLED` | `false` | The Discord switch. |
| `DISCORD_BOT_TOKEN` | none | The bot's token; needed to send. |
| `DISCORD_OAUTH_CLIENT_ID`, `DISCORD_OAUTH_CLIENT_SECRET` | none | The OAuth client of the same application; needed to link. |
| `DISCORD_GUILD_ID` | none | The id of the DotaOps server; needed to link. |
| `DISCORD_OAUTH_REDIRECT_URL` | `http://localhost:3000/auth/discord/callback` | The frontend callback page. The Discord application must list the same URL. |

Rarely changed: `RESEND_API_BASE_URL`, `DISCORD_API_BASE_URL`, `DISCORD_OAUTH_AUTHORIZE_URL`,
`DISCORD_OAUTH_STATE_TTL` (10m) and the timeouts `RESEND_CONNECT_TIMEOUT`, `RESEND_READ_TIMEOUT`,
`DISCORD_CONNECT_TIMEOUT`, `DISCORD_READ_TIMEOUT` (2s and 5s). The worker's settings are
`DOTAOPS_NOTIFICATION_WORKER_*`. Every key comes from the environment; none is in the repository, and both test
profiles pin the channels off, so a test run never reads a developer's keys.

Outside the backend:

- **Resend.** With the test sender `onboarding@resend.dev`, Resend delivers only to the address the account was
  created with; any other recipient's row fails with HTTP 403. Sending to everyone needs a verified domain and a
  sender on it.
- **Discord application.** A bot, and under OAuth2 > Redirects the value of `DISCORD_OAUTH_REDIRECT_URL` for each
  site (local and hosted). The bot must be a member of the DotaOps server with the Create Invite permission, which
  lets it add the users who link.

### First check with real keys

1. Set the two switches to `true` beside the keys and start the backend. The log must say
   `Notification channels: email on, Discord messages on, Discord linking on.`
2. Sign in as an admin whose email is the Resend account's own address, and connect Discord on the profile page.
   The bot's "Discord connected" direct message arrives within the worker's poll interval.
3. Press Send test there. The answer names the three channels; the worker sends within its poll interval
   (10 seconds), so the email and the direct message arrive within a minute.
4. If one does not arrive, read `status`, `attempt_count` and `last_error` of the row in `notification_outbox`.

### Limits

- Exactly-once delivery is not possible. If a provider accepts a message and the database write after it fails, a
  resend after Discord's nonce window (a few minutes) or Resend's 24 hours is a second message.
- A user who leaves the DotaOps server, blocks the bot or takes no direct messages from server members cannot be
  reached; those rows fail for good and are not retried later.
- Users cannot choose channels or events: an email address and a linked Discord account each get every event.
- A message is the in-app notification's title and text in one layout; only the link differs by type. The texts are
  English, like the interface. Notifications queued before 11 December 2026 keep the Slovenian text they were
  written with.

### Tests

The providers are tested against `FakeHttpApi`, a JDK `HttpServer` on a loopback port that stands in for Resend and
Discord. No test calls the real services.

- `NotificationDeliveryIntegrationTest` (Postgres): an approved registration delivered in the app, by email and as a
  Discord message, each once; the admin test notification on every channel, and refused for a player; one row per
  channel for a repeated event; only the in-app row for a recipient without an address or a link; a rate-limited email
  retried with the same `Idempotency-Key` and delivered once; an address the provider refuses and a recipient who
  takes no direct messages ending their rows, with no address in the row; a provider that stays down ending the row
  as `failed` after the last attempt with one nonce throughout; unlinking stopping queued messages.
- `DiscordLinkIntegrationTest` (Postgres, MockMvc): link, status and unlink; the welcome row queued with the link,
  and none for a refused link; another user's state and a made-up state link nothing and call Discord not at all; an
  account linked to another profile; relinking; Discord's answers mapped to `400` and `503`; validation; `401` signed
  out.
- `NotificationOutboxIntegrationTest`: a released claim goes back to the queue without counting an attempt.
- Unit tests: `EmailNotificationDeliveryProviderTest`, `DiscordNotificationDeliveryProviderTest` (every row of the
  table above, and no secret in an error), `NotificationOutboxProcessorTest` (backoff, the provider's wait, the
  redacted unexpected error, the lease), `NotificationOutboxServiceTest` (fan-out, the Discord welcome),
  `NotificationMessageComposerTest` (links, escaping, limits), `DiscordLinkServiceTest` (the link and its welcome in
  one transaction after Discord answered), `DiscordLinkStateTest`, `NotificationChannelSettingsCheckTest`.
- Frontend `discord-link.test.ts` (the status and callback parsers, an `https`-only authorization URL) and the test
  notification cases in `notifications.test.ts`.

Not covered by a test: a send to the real Resend and Discord. That is the first check above.
