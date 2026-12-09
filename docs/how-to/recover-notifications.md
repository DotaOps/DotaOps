# Recover notifications

What to do when notifications are not sent, or end as failed.

> **Status:** current · **Tested:** 9 December 2026 on a local stack at `f24a113`, with the email provider replaced
> by an address that refuses connections. Not run on the hosted demo, and not with Resend or Discord.

## In short

- **The inbox does not wait for the worker.** A user sees a notification in the app as soon as its change is saved.
- **Email and Discord need the worker.** A running worker retries by itself, 5 times with growing delays.
- **A failed row stays failed.** There is no retry button or request for it yet.

## First: what state is it in?

Run this read-only query, in the Supabase SQL editor or with `psql`:

```sql
select channel, status, count(*),
       min(next_attempt_at) filter (where status = 'queued') as oldest_due
from public.notification_outbox
group by 1, 2
order by 1, 2;
```

| You see | It means | Go to |
| --- | --- | --- |
| `queued` rows with an `oldest_due` minutes in the past | Nothing is taking work | [Nothing is sent](#nothing-is-sent) |
| `processing` rows that do not change | A worker died after its claim | [Stuck in processing](#stuck-in-processing) |
| `failed` rows | Delivery gave up | [Failed notifications](#failed-notifications) |
| Only `delivered` rows | Everything was sent | Nothing to do |

## Nothing is sent

1. Check that the backend is up: `GET /actuator/health/readiness` answers `200`.
2. Check the setting `DOTAOPS_NOTIFICATION_WORKER_ENABLED`. With `false`, rows are written and never sent.
3. Set it to `true` (or remove it) and restart the backend.

To send what is waiting without a restart, an admin can run the worker once:

```text
POST /api/admin/notifications/outbox/process
```

The answer counts what happened: `processedCount`, `deliveredCount`, `failedCount`, `deferredCount`.

## Stuck in processing

```sql
select id, channel, attempt_count, lease_expires_at
from public.notification_outbox
where status = 'processing' and lease_expires_at < now() - interval '2 minutes';
```

A running worker takes such a row back on its next look. So does the manual run above.

## Failed notifications

```sql
select id, channel, type, attempt_count, last_error, updated_at
from public.notification_outbox
where status = 'failed' and updated_at > now() - interval '1 day'
order by updated_at desc;
```

| `last_error` starts with | Cause | Fix |
| --- | --- | --- |
| "The email provider could not be reached" | Resend is down, or its address setting is wrong | Wait, or correct the setting |
| "The email provider rejected the API key" | A wrong or revoked `RESEND_API_KEY` | Set a valid key; see [Rotate a secret](rotate-a-secret.md) |
| "The email provider rejected the message" | Resend refused it, for example an unverified sender | Read the code in the text; correct the sender |
| "Discord rejected the bot token" | A wrong or reset `DISCORD_BOT_TOKEN` | Set a valid token |
| "The recipient does not accept direct messages", "shares no Discord server" | The user blocked the bot or left the server | Nothing; this row stays failed |

Then check the channel with a test: an admin opens the profile page and presses **Send test**, or calls
`POST /api/admin/notifications/test`. The answer names the channels that got a row.

## Send a failed row again

There is no request for this yet; it is part of the open issue "36. Implementiraj Notification Inbox in admin
diagnostiko". Fixing the cause makes new notifications work. The failed ones stay failed.

If one failed message must still go out, the row can be queued again in the database. This is a write to the
database outside the application:

```sql
update public.notification_outbox
set status = 'queued', attempt_count = 0, next_attempt_at = now(), last_error = null
where id = '<id>' and status = 'failed';
```

> [!WARNING]
> - Change one row at a time, by its `id`. Never requeue a whole channel.
> - The audit log records the change without an actor. Note who did it and why, outside the system.
> - A provider may have accepted the message before the failure. The user can then get it twice.

## Check that it worked

- The first query shows no old `queued` row, no stuck `processing` row and no new `failed` row.
- The test notification arrives on the channel.

## How this page was checked

On a fresh local stack with the demo seed, with one seeded player changed to an admin in that database:

- With the worker off, a test notification stayed `queued`, and the unread count of the inbox was already 1.
- The row was set to `processing` with an ended claim. One manual run delivered it.
- With email on and its address set to a local port that refuses connections, the email row was retried and then
  ended as `failed` with the text "The email provider could not be reached." The in-app row was delivered.
- The update above queued the failed row again. The worker tried it again, and the audit log recorded the change
  without an actor.

No message was sent to Resend or Discord. Only the first row of the failure table was reproduced; the other texts
were read from the code.

## Related

- [Notifications](../features/notifications.md): events, channels and delivery rules
- [notifications.md](../reference/notifications.md): the settings and limits of email and Discord
- [observability.md](../reference/observability.md), section 7: the alerts that lead here
