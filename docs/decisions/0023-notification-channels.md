# 23. Discord notifications are direct messages, and email uses an HTTPS API

> **Status:** accepted · **Decided:** 8 December 2026 · **Recorded:** 9 December 2026

## Context

The [outbox](0007-notification-outbox.md) holds one row for each recipient and channel. Two outside channels were
to be added: Discord and email. The hosted backend runs on Render's free plan.

## Decision

- **Discord:** a direct message from a DotaOps bot to a user who linked their Discord account. Linking is the
  user's consent.
- **Email:** Resend's HTTPS API. Until a domain is verified, the sender is Resend's test address.
- Both are off until they are configured. The in-app inbox always works.

## Alternatives

| Option | Why not |
| --- | --- |
| Post to one Discord channel through a webhook | Both captains of a match would cause two posts; events of a private tournament would reach a shared channel; nobody would have opted in |
| Email only | A profile that signed in with Steam has no email address |
| Email over SMTP | Render's free plan blocks the SMTP ports 25, 465 and 587 |

## Consequences

- One outbox row is one message to one person, on every channel.
- A user who has not linked Discord gets no Discord row at all. If a linked user has left the DotaOps server or
  blocks the bot, the row fails at once and is not retried.
- With the test sender, Resend delivers only to the address of the Resend account. Email to other users is
  therefore not shown on the hosted demo.
- A repeated send is safe: the notification id travels as Resend's idempotency key and as Discord's nonce. The
  nonce protects for a few minutes only.

## Evidence

| What | Where |
| --- | --- |
| Description | [Notifications](../features/notifications.md), [notifications.md](../reference/notifications.md) |
| Code | `EmailNotificationDeliveryProvider`, `DiscordNotificationDeliveryProvider` in `notification/service/` |
| Tests | `NotificationDeliveryIntegrationTest` |
| Where it was decided | [open-issues-plan.md](../plans/open-issues-plan.md), the section on the issue "37. Implementiraj email in Discord notification providerja" |
