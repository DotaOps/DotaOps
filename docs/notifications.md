# Notification inbox (36. Implementiraj Notification Inbox in admin diagnostiko)

The player half of the issue: the signed-in user's in-app notifications, an unread count in the header and read
markers that the backend keeps. The admin half (outbox diagnostics and requeue) is not built yet; see
[open-issues-plan.md](open-issues-plan.md).

Notifications are rows of `notification_outbox` with `channel = 'in_app'`. `NotificationOutboxService` writes them for a
team application (to the tournament organizer), its approval or rejection (to the team captain) and a scheduled match
(to both captains). Email and Discord rows of the same event (issue 37) are never listed here.

Code: `NotificationController`, `NotificationService`, `NotificationOutboxRepository` (`findInAppPage`, `countInApp`),
`NotificationInboxItem`. Frontend: `lib/notification-*.ts`, `components/notifications/`, the page `/obvestila`.

## Access

Every route is under `/api/me/notifications`, needs a signed-in user (`401` without one) and reads only rows whose
`recipient_profile_id` is the caller's profile. Another user's notification, or a row of another channel, is `404` on
`POST /{id}/read` and is never counted or listed. Read markers are audited ([audit-log.md](audit-log.md)).

## Routes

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

## Frontend

- The bell beside the profile in the header shows the unread count (none at 0, at most "99+") and opens
  `/obvestila`. It reads `/unread-count` when the header mounts, and again on navigation or when the tab becomes
  visible if the last read is older than 30 seconds. There is no polling.
- `/obvestila` lists 20 a page with Previous and Next, and has loading, empty and error (with Try again) states. Each
  unread row has Mark read; the page has Mark all read. The links go to the organizer's registrations of the
  tournament (a new application), or to the tournament page (a decision or a scheduled match). Following the link of
  an unread notification marks it read.
- The badge and the page share the count (`lib/notification-unread.ts`), so a read marker on the page updates the
  badge at once. After a reload both are read again from the backend.

## Tests

- `NotificationInboxIntegrationTest` (Postgres): paging and order, the unread count, another user's rows neither
  listed nor readable, an email row left out, read and read-all on the next request and only on the caller's rows, `401`
  signed out, no payload in the inbox.
- `NotificationServiceTest`, `NotificationControllerTest`, `NotificationInboxItemTest` (paging rules, validation, the
  target from the payload).
- Frontend `notifications.test.ts` (parser, links, badge, times) and Cypress `player-notifications.cy.ts` (badge,
  paging, read and read-all across a reload, empty and error states, the real inbox); `/obvestila` is in
  `protected-routes.cy.ts`.
