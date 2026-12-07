-- #156: the notification outbox gets an event key and worker claims.
-- Rows are written in the transaction of the change they report (NotificationOutboxWriter, MANDATORY), so a rolled
-- back change leaves no row. A worker claims due rows with FOR UPDATE SKIP LOCKED and a lease, and finishes them by
-- claim token, as MatchImportRepository.claimNext does for imports. 'failed' stays the final status for rows given up
-- on; next_attempt_at, attempt_count and last_error keep their V27 meaning.

alter table public.notification_outbox
  add column if not exists event_key text,
  add column if not exists claim_token uuid,
  add column if not exists lease_expires_at timestamptz;

alter table public.notification_outbox
  drop constraint if exists notification_outbox_event_key_length,
  add constraint notification_outbox_event_key_length
    check (event_key is null or char_length(event_key) between 1 and 300);

-- The same domain event (for example one review of one registration) is written once, whoever retries it.
create unique index if not exists notification_outbox_event_key_idx
  on public.notification_outbox(recipient_profile_id, channel, event_key)
  where event_key is not null;

-- Due queued rows, and processing rows whose lease ran out.
create index if not exists notification_outbox_claim_idx
  on public.notification_outbox(next_attempt_at, created_at)
  where status in ('queued', 'processing');

comment on column public.notification_outbox.event_key is
  'Idempotency key of the domain event this row reports; unique per recipient and channel. Null for older rows.';
comment on column public.notification_outbox.claim_token is
  'Token of the worker claim that is delivering the row; finishing requires it (#156).';
comment on column public.notification_outbox.lease_expires_at is
  'When the current claim expires and another worker may reclaim the row.';
