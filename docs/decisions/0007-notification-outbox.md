# 7. Notifications go through a transactional outbox

> **Status:** accepted · **In force since:** migrations V27 and V47 · **Recorded:** 9 December 2026

## Context

When an organizer approves a registration, the captain should be told: in the app, by email, on Discord. Email and
Discord are outside services that can be slow or fail.

Two things must not happen. A notification must not be sent for a change that was rolled back. A change must not
fail because a notification could not be sent.

## Decision

The service that makes the change also inserts notification rows into `notification_outbox`, **in the same
transaction**. A background worker delivers them afterwards and retries failures.

The writer refuses to run outside a transaction, so this cannot be skipped by accident.

## Alternatives

| Option | Why not |
| --- | --- |
| Send inside the request | A slow provider slows the request; a rolled-back change may already have sent an email |
| Send after the commit, without a table | A crash between the commit and the send loses the notification |
| A message broker | The broker and the database cannot commit together without the same outbox |

## Consequences

- A notification exists exactly when its change exists.
- Delivery is at least once. A row that was delivered but not marked can be sent again after a crash.
- Each channel is its own row, so email can fail and be retried while the inbox entry is already there.
- Delivery is delayed by up to the worker's poll interval.

## Evidence

| What | Where |
| --- | --- |
| Description | [Notifications](../features/notifications.md), [notifications.md](../reference/notifications.md) |
| Code | `notification/service/NotificationOutboxWriter.java`, `NotificationOutboxProcessor.java` |
| Tests | `NotificationOutboxIntegrationTest`, `NotificationDeliveryIntegrationTest` |
