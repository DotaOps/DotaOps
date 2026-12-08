-- 46. Uvedi observability, health, metrics in SLO (#184).
--
-- Queued work remembers the request that queued it. The import and notification workers put this id back into the
-- log context while they process the row, so the worker's log lines and the audit rows its transactions write carry
-- the same request id (X-Request-Id) as the request (docs/observability.md). Work queued by a background job stores
-- the job's run id instead; the column is null when no id was known.

alter table public.match_imports
  add column if not exists correlation_id text;
alter table public.match_imports
  drop constraint if exists match_imports_correlation_id_format;
alter table public.match_imports
  add constraint match_imports_correlation_id_format
  check (correlation_id is null or correlation_id ~ '^[A-Za-z0-9._-]{8,64}$');

comment on column public.match_imports.correlation_id is
  'The request id (X-Request-Id) or job run id that queued or last requeued the import; null when none was known.';

alter table public.notification_outbox
  add column if not exists correlation_id text;
alter table public.notification_outbox
  drop constraint if exists notification_outbox_correlation_id_format;
alter table public.notification_outbox
  add constraint notification_outbox_correlation_id_format
  check (correlation_id is null or correlation_id ~ '^[A-Za-z0-9._-]{8,64}$');

comment on column public.notification_outbox.correlation_id is
  'The request id (X-Request-Id) or job run id whose change queued the notification; null when none was known.';
