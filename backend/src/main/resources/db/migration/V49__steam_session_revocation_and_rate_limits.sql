-- #147: Steam sessions can be revoked on logout, and rate-limit counters are shared by every backend instance.
--
-- Both tables are backend-only: the browser roles get nothing, as for private.steam_login_states (V3).

create table if not exists private.steam_session_revocations (
  session_id uuid primary key,
  profile_id uuid not null references public.profiles(id) on delete cascade,
  expires_at timestamptz not null,
  revoked_at timestamptz not null default now()
);

alter table private.steam_session_revocations enable row level security;
revoke all on table private.steam_session_revocations from public, anon, authenticated;
grant all on table private.steam_session_revocations to service_role;

create index if not exists steam_session_revocations_expires_idx
  on private.steam_session_revocations (expires_at);

comment on table private.steam_session_revocations is
  'Steam session cookies revoked by logout, by the cookie''s jti. A row is kept until the cookie would have expired.';

create table if not exists private.rate_limit_counters (
  counter_key text not null,
  window_start timestamptz not null,
  request_count integer not null default 1,
  expires_at timestamptz not null,
  primary key (counter_key, window_start),
  constraint rate_limit_counters_key_length check (char_length(counter_key) between 1 and 300),
  constraint rate_limit_counters_count_positive check (request_count > 0)
);

alter table private.rate_limit_counters enable row level security;
revoke all on table private.rate_limit_counters from public, anon, authenticated;
grant all on table private.rate_limit_counters to service_role;

create index if not exists rate_limit_counters_expires_idx
  on private.rate_limit_counters (expires_at);

comment on table private.rate_limit_counters is
  'Fixed-window request counters per scope and subject (user id or client IP). Rows expire after a few minutes.';
