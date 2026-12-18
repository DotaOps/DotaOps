-- Private player summaries for the games available from OpenDota's history endpoint.
-- They do not imply that a ten-player match or a replay was imported.
create table public.personal_match_history (
  id uuid primary key default gen_random_uuid(),
  profile_id uuid not null references public.profiles(id) on delete cascade,
  account_id bigint not null check (account_id between 1 and 4294967295),
  dota_match_id text not null check (dota_match_id ~ '^[1-9][0-9]*$'),
  played_at timestamptz,
  dota_hero_id integer,
  radiant boolean not null,
  won boolean not null,
  kills integer not null check (kills >= 0),
  deaths integer not null check (deaths >= 0),
  assists integer not null check (assists >= 0),
  gold_per_min integer,
  xp_per_min integer,
  last_hits integer,
  denies integer,
  net_worth integer,
  hero_damage integer,
  tower_damage integer,
  hero_healing integer,
  level integer,
  duration_seconds integer,
  unique (profile_id, account_id, dota_match_id)
);

alter table public.personal_match_history enable row level security;
revoke all on public.personal_match_history from public, anon, authenticated;
