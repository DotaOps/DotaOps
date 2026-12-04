-- Phase 1 of docs/analytics-data-plan.md (section 4.1): linked imports (#157) and the
-- background import worker with expiring claims (#159).

-- #157: an optional OpenDota team identity, used first when resolving which local team
-- played Radiant and which played Dire in an imported game.
alter table public.teams
  add column if not exists opendota_team_id bigint;

alter table public.teams drop constraint if exists teams_opendota_team_id_positive;
alter table public.teams add constraint teams_opendota_team_id_positive
  check (opendota_team_id is null or opendota_team_id > 0);

create unique index if not exists teams_opendota_team_id_key
  on public.teams(opendota_team_id)
  where opendota_team_id is not null;

-- #157: how a linked game's sides were decided, so the organizer UI and audit can tell an
-- automatic resolution from an organizer's explicit pick.
alter table public.match_games
  add column if not exists side_source text;

alter table public.match_games drop constraint if exists match_games_side_source_allowed;
alter table public.match_games add constraint match_games_side_source_allowed
  check (side_source is null or side_source in ('opendota_team', 'roster', 'organizer'));

-- #159: claim and retry bookkeeping for the scheduled worker.
--   next_attempt_at   earliest time a queued import may be claimed (retry backoff)
--   lease_expires_at  a processing claim older than this is abandoned and may be reclaimed
--   claim_token       identifies the current claim, so a worker whose lease was taken over
--                     cannot overwrite the newer claim's result
alter table public.match_imports
  add column if not exists next_attempt_at timestamptz not null default now(),
  add column if not exists lease_expires_at timestamptz,
  add column if not exists claim_token uuid;

create index if not exists match_imports_claimable_idx
  on public.match_imports(next_attempt_at, requested_at)
  where status = 'queued';

create index if not exists match_imports_processing_lease_idx
  on public.match_imports(lease_expires_at)
  where status = 'processing';

-- New error codes:
--   SIDE_RESOLUTION_FAILED  neither team ids nor rosters decide the sides; the organizer must pick
--   SIDE_CONFLICT           the payload's teams contradict the match or an explicit pick
--   PROCESSING_ABANDONED    claims kept expiring until the attempt cap was reached
alter table public.match_imports drop constraint if exists match_imports_error_code_allowed;
alter table public.match_imports add constraint match_imports_error_code_allowed
  check (
    error_code is null
    or error_code in (
      'MATCH_NOT_FOUND',
      'RATE_LIMITED',
      'PROVIDER_UNAVAILABLE',
      'PROVIDER_TIMEOUT',
      'INVALID_PROVIDER_RESPONSE',
      'SIDE_RESOLUTION_FAILED',
      'SIDE_CONFLICT',
      'PROCESSING_ABANDONED'
    )
  );

alter table public.match_import_events drop constraint if exists match_import_events_error_code_allowed;
alter table public.match_import_events add constraint match_import_events_error_code_allowed
  check (
    error_code is null
    or error_code in (
      'MATCH_NOT_FOUND',
      'RATE_LIMITED',
      'PROVIDER_UNAVAILABLE',
      'PROVIDER_TIMEOUT',
      'INVALID_PROVIDER_RESPONSE',
      'SIDE_RESOLUTION_FAILED',
      'SIDE_CONFLICT',
      'PROCESSING_ABANDONED'
    )
  );
