# Notifications

How users learn that something happened to their team or tournament.

> **Status:** current · **Verified:** 9 December 2026 against the code at `f24a113`

## In short

- An event writes notification rows in the same transaction as the change itself.
- A background worker delivers them: to the in-app inbox, by email, and as a Discord direct message.
- Email and Discord are off until they are configured. The inbox always works.

## Events

| Event | Goes to |
| --- | --- |
| A team applies to a tournament | The tournament's organizer |
| The application is approved or rejected | The team's captain |
| A match is scheduled | Both captains |
| A user links a Discord account | That user, as a Discord message only |

## How a notification travels

```mermaid
sequenceDiagram
  participant S as Service
  participant O as notification_outbox
  participant W as Outbox worker
  participant P as Channel
  S->>O: insert rows, in the event's transaction
  W->>O: claim due rows
  W->>P: deliver
  P-->>W: ok, or an error
  W->>O: delivered, or queued again with a delay
```

There is one row per recipient and channel. Sending the same decision twice creates no second notification.

## Channels

| Channel | Delivered to | Needs |
| --- | --- | --- |
| `in_app` | The inbox at `/obvestila`, with a count on the bell | Nothing |
| `email` | The user's email address, through Resend | `DOTAOPS_NOTIFICATION_EMAIL_ENABLED` and a Resend key |
| `discord` | A direct message from the bot | `DOTAOPS_NOTIFICATION_DISCORD_ENABLED`, a bot, and a linked Discord account |

A user links Discord on their profile (`/api/me/discord`).

## Delivery rules

- The worker runs every 10 seconds and takes up to 50 rows.
- A failed delivery is tried again: first after 1 minute, then with a growing delay up to 1 hour.
- After 5 attempts the row is `failed` and keeps its last error.
- A user reads only their own notifications. Another user's notification answers `404`.

## Not built yet

The admin view of the outbox (diagnostics and requeue) does not exist. An admin can only send a test
notification and trigger one processing run through the API.

## Where to look

| What | Where |
| --- | --- |
| Writing | `notification/service/NotificationOutboxService.java`, `NotificationOutboxWriter.java` |
| Delivering | `NotificationOutboxWorker.java`, `NotificationOutboxProcessor.java`, the three `*DeliveryProvider` classes |
| Inbox | `notification/web/NotificationController.java`, `frontend/src/components/notifications/` |
| Data | `notification_outbox` |
| Full description: routes, settings, provider setup | [notifications.md](../reference/notifications.md) |
| Tests | `NotificationOutboxIntegrationTest`, `NotificationDeliveryIntegrationTest`, `NotificationInboxIntegrationTest`, Cypress `player-notifications.cy.ts` |

Related: [Background jobs](../architecture/background-jobs.md),
[Notifications go through an outbox](../decisions/0007-notification-outbox.md).

Why it is built this way: [the choice of channels](../decisions/0023-notification-channels.md).
