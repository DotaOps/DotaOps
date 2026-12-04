-- Advanced match metrics (#170, plan decision 17; metric dictionary in docs/analytics-metric-dictionary.md).
--
-- Typed, nullable per-player columns on match_players and two child fact tables for the draft and objectives.
-- Every new value is null when the game is not parsed by OpenDota (match_games.opendota_parse_version is null),
-- when the payload lacks the field, or when the provider value is outside its valid range: missing is never zero.
-- The importer fills them idempotently; reimporting a game replaces its rows.

alter table public.match_games
  add column if not exists opendota_parse_version integer,
  add column if not exists analytics_normalizer_version smallint,
  add column if not exists first_blood_seconds integer;

alter table public.match_games
  add constraint match_games_opendota_parse_version_check
    check (opendota_parse_version is null or opendota_parse_version > 0),
  add constraint match_games_analytics_normalizer_version_check
    check (analytics_normalizer_version is null or analytics_normalizer_version > 0),
  add constraint match_games_first_blood_seconds_check
    check (first_blood_seconds is null or first_blood_seconds >= 0);

alter table public.match_players
  add column if not exists position smallint,
  add column if not exists position_confidence text,
  add column if not exists lane smallint,
  add column if not exists is_roaming boolean,
  add column if not exists last_hits_10 integer,
  add column if not exists denies_10 integer,
  add column if not exists gold_10 integer,
  add column if not exists xp_10 integer,
  add column if not exists lane_efficiency_pct smallint,
  add column if not exists observers_placed integer,
  add column if not exists sentries_placed integer,
  add column if not exists observers_killed integer,
  add column if not exists sentries_killed integer,
  add column if not exists camps_stacked integer,
  add column if not exists stun_seconds numeric(8, 2),
  add column if not exists teamfight_participation numeric(5, 4),
  add column if not exists tower_kills integer,
  add column if not exists roshan_kills integer,
  add column if not exists firstblood_claimed boolean;

-- lane_role (text, added in V2) was never written; it now holds the lane role named by OpenDota's lane_role code.
alter table public.match_players
  add constraint match_players_position_check check (position is null or position between 1 and 5),
  add constraint match_players_position_confidence_check
    check (position_confidence is null or position_confidence in ('high', 'medium', 'low')),
  add constraint match_players_position_confidence_pair_check
    check ((position is null) = (position_confidence is null)),
  add constraint match_players_lane_check check (lane is null or lane between 1 and 5),
  add constraint match_players_lane_role_check
    check (lane_role is null or lane_role in ('safe', 'mid', 'off', 'jungle')),
  add constraint match_players_laning_check check (
    (last_hits_10 is null or last_hits_10 >= 0)
    and (denies_10 is null or denies_10 >= 0)
    and (gold_10 is null or gold_10 >= 0)
    and (xp_10 is null or xp_10 >= 0)
    and (lane_efficiency_pct is null or lane_efficiency_pct >= 0)),
  add constraint match_players_vision_check check (
    (observers_placed is null or observers_placed >= 0)
    and (sentries_placed is null or sentries_placed >= 0)
    and (observers_killed is null or observers_killed >= 0)
    and (sentries_killed is null or sentries_killed >= 0)
    and (camps_stacked is null or camps_stacked >= 0)),
  add constraint match_players_fight_check check (
    (stun_seconds is null or stun_seconds >= 0)
    and (teamfight_participation is null or teamfight_participation between 0 and 1)
    and (tower_kills is null or tower_kills >= 0)
    and (roshan_kills is null or roshan_kills >= 0));

create index if not exists match_players_position_idx
  on public.match_players(position)
  where position is not null;

-- Draft: every pick and ban in order, as OpenDota reports it for captains-mode games.
create table if not exists public.match_game_draft (
  id uuid primary key default gen_random_uuid(),
  match_game_id uuid not null references public.match_games(id) on delete cascade,
  draft_order smallint not null check (draft_order >= 0),
  is_pick boolean not null,
  team_side text not null check (team_side in ('RADIANT', 'DIRE')),
  dota_hero_id integer not null check (dota_hero_id > 0),
  hero_id uuid references public.heroes(id),
  created_at timestamptz not null default now(),
  unique (match_game_id, draft_order)
);

create index if not exists match_game_draft_hero_idx on public.match_game_draft(dota_hero_id);

-- Objectives: towers, barracks, ancients, Roshan, Aegis, Tormentor and first blood, with the side that gained them.
create table if not exists public.match_game_objectives (
  id uuid primary key default gen_random_uuid(),
  match_game_id uuid not null references public.match_games(id) on delete cascade,
  seq smallint not null check (seq >= 0),
  time_seconds integer not null,
  objective text not null
    check (objective in ('tower', 'barracks', 'ancient', 'roshan', 'aegis', 'tormentor', 'first_blood')),
  team_side text check (team_side in ('RADIANT', 'DIRE')),
  player_slot integer,
  detail text check (detail is null or length(detail) <= 80),
  created_at timestamptz not null default now(),
  unique (match_game_id, seq)
);

create index if not exists match_game_objectives_type_idx
  on public.match_game_objectives(match_game_id, objective);

-- Same read rule as match_games; writes only through the backend (V35: no browser writes).
alter table public.match_game_draft enable row level security;
alter table public.match_game_objectives enable row level security;

create policy "match draft is readable with match"
on public.match_game_draft for select
to anon, authenticated
using (exists (
  select 1 from public.match_games mg
  where mg.id = match_game_draft.match_game_id
    and private.can_read_match(mg.match_id)));

create policy "match objectives are readable with match"
on public.match_game_objectives for select
to anon, authenticated
using (exists (
  select 1 from public.match_games mg
  where mg.id = match_game_objectives.match_game_id
    and private.can_read_match(mg.match_id)));

revoke insert, update, delete on table public.match_game_draft, public.match_game_objectives
  from public, anon, authenticated;
grant select on table public.match_game_draft, public.match_game_objectives to anon, authenticated;

grant select (opendota_parse_version, analytics_normalizer_version, first_blood_seconds)
  on public.match_games to anon, authenticated;

grant select (
  position, position_confidence, lane, is_roaming,
  last_hits_10, denies_10, gold_10, xp_10, lane_efficiency_pct,
  observers_placed, sentries_placed, observers_killed, sentries_killed, camps_stacked,
  stun_seconds, teamfight_participation, tower_kills, roshan_kills, firstblood_claimed
) on public.match_players to anon, authenticated;
