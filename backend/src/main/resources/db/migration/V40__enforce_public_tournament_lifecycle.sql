-- Public tournament lifecycle at the database level (task 06 / #145).
--
-- A tournament, and everything under it, is public only when it is flagged public and its status is registration,
-- published, live or finished (security model section 12; analytics contract section 16.3). The backend applies this
-- rule through PublicTournamentVisibility and TournamentStatus.isPublicVisible. The database checked only is_public,
-- so a draft or archived tournament with is_public = true could be read straight through the Supabase Data API.
-- New tournaments start as draft with is_public = true, so every fresh draft was exposed.
--
-- Changed:
--   * private.can_read_tournament: the public branch also needs a public status. The staff branch
--     (can_officiate_tournament) and the captain branch stay as they are. Every read policy that calls it, directly
--     or through can_read_match, can_read_match_game and can_read_registration, follows: tournaments,
--     tournament_staff, tournament_groups, tournament_group_teams, tournament_registrations,
--     tournament_registration_members, matches, match_slots, match_games, match_imports, match_import_events,
--     match_players, match_game_draft and match_game_objectives.
--   * v_player_metrics, v_team_metrics, v_hero_metrics (bodies from V38), v_tournament_metrics (V24) and
--     public_match_import_status (V20): the same status condition next to t.is_public. The views are
--     security_invoker, so for anon the policies above already hide the rows; the condition keeps the views
--     public-only for signed-in staff too. Columns and grants stay the same (create or replace).
-- Not changed: v_group_standings already checks the status (V16). The mv_* materialized views are readable only by
-- service_role.
--
-- The status list must match TournamentStatus.isPublicVisible. PublicTournamentLifecycleDatabaseIntegrationTest checks
-- every status against it.

create or replace function private.can_read_tournament(target_tournament_id uuid)
returns boolean
language sql
stable
security definer
set search_path = public
as $$
  select exists (
      select 1
      from public.tournaments t
      where t.id = target_tournament_id
        and t.is_public
        and t.status in ('registration', 'published', 'live', 'finished')
    )
    or private.can_officiate_tournament(target_tournament_id)
    or exists (
      select 1
      from public.tournament_registrations tr
      where tr.tournament_id = target_tournament_id
        and tr.status in ('pending', 'approved', 'waitlisted')
        and private.is_team_captain(tr.team_id)
    )
$$;

comment on function private.can_read_tournament(uuid) is
  'Public tournament (is_public and status registration, published, live or finished), tournament staff, or the captain of a pending, approved or waitlisted registration (V40).';

create or replace view public.v_player_metrics
with (security_invoker = true)
as
select
  p.id as profile_id,
  coalesce(p.display_name, p.nickname, 'Unknown player') as display_name,
  mp.team_id,
  tm.name as team_name,
  m.tournament_id,
  t.title as tournament_name,
  count(*)::integer as games_played,
  count(*) filter (where outcome.won)::integer as wins,
  count(*) filter (where not outcome.won)::integer as losses,
  round(((count(*) filter (where outcome.won))::numeric / greatest(count(*), 1)) * 100, 2) as win_rate,
  coalesce(sum(mp.kills), 0)::integer as kills,
  coalesce(sum(mp.deaths), 0)::integer as deaths,
  coalesce(sum(mp.assists), 0)::integer as assists,
  round(avg(mp.kills), 2) as avg_kills,
  round(avg(mp.deaths), 2) as avg_deaths,
  round(avg(mp.assists), 2) as avg_assists,
  round((coalesce(sum(mp.kills), 0) + coalesce(sum(mp.assists), 0))::numeric
    / greatest(coalesce(sum(mp.deaths), 0), 1), 2) as kda,
  round(avg(mp.gold_per_min), 2) as avg_gpm,
  round(avg(mp.xp_per_min), 2) as avg_xpm,
  round(avg(mp.hero_damage), 2) as avg_hero_damage
from public.match_players mp
left join public.match_games mg on mg.id = mp.match_game_id
join public.matches m on m.id = coalesce(mg.match_id, mp.match_id)
join public.tournaments t on t.id = m.tournament_id
join public.profiles p on p.id = mp.profile_id
left join public.teams tm on tm.id = mp.team_id
cross join lateral (
  select case
    when mg.id is null then mp.is_winner
    when mg.winner_team_id is null then null
    when mp.team_id is null then mp.is_winner
    else mg.winner_team_id = mp.team_id
  end as won
) outcome
where t.is_public
  and t.status in ('registration', 'published', 'live', 'finished')
  and mp.profile_id is not null
  and outcome.won is not null
group by p.id, p.display_name, p.nickname, mp.team_id, tm.name, m.tournament_id, t.title;

create or replace view public.v_team_metrics
with (security_invoker = true)
as
select
  tm.id as team_id,
  tm.name as team_name,
  m.tournament_id,
  t.title as tournament_name,
  count(distinct coalesce(mp.match_game_id::text, mp.match_id::text))::integer as games_played,
  count(distinct coalesce(mp.match_game_id::text, mp.match_id::text))
    filter (where outcome.won)::integer as wins,
  count(distinct coalesce(mp.match_game_id::text, mp.match_id::text))
    filter (where not outcome.won)::integer as losses,
  round(((count(distinct coalesce(mp.match_game_id::text, mp.match_id::text))
    filter (where outcome.won))::numeric
    / greatest(count(distinct coalesce(mp.match_game_id::text, mp.match_id::text)), 1)) * 100, 2) as win_rate,
  coalesce(sum(mp.kills), 0)::integer as total_kills,
  coalesce(sum(mp.deaths), 0)::integer as total_deaths,
  coalesce(sum(mp.assists), 0)::integer as total_assists,
  round(coalesce(sum(mp.kills), 0)::numeric
    / greatest(count(distinct coalesce(mp.match_game_id::text, mp.match_id::text)), 1), 2) as avg_kills,
  round(coalesce(sum(mp.deaths), 0)::numeric
    / greatest(count(distinct coalesce(mp.match_game_id::text, mp.match_id::text)), 1), 2) as avg_deaths,
  round(coalesce(sum(mp.assists), 0)::numeric
    / greatest(count(distinct coalesce(mp.match_game_id::text, mp.match_id::text)), 1), 2) as avg_assists,
  round((coalesce(sum(mp.kills), 0) + coalesce(sum(mp.assists), 0))::numeric
    / greatest(coalesce(sum(mp.deaths), 0), 1), 2) as avg_kda,
  round(avg(mp.gold_per_min), 2) as avg_gpm,
  round(avg(mp.xp_per_min), 2) as avg_xpm,
  round(avg(mp.hero_damage), 2) as avg_hero_damage
from public.match_players mp
left join public.match_games mg on mg.id = mp.match_game_id
join public.matches m on m.id = coalesce(mg.match_id, mp.match_id)
join public.tournaments t on t.id = m.tournament_id
join public.teams tm on tm.id = mp.team_id
cross join lateral (
  select case
    when mg.id is null then mp.is_winner
    when mg.winner_team_id is null then null
    else mg.winner_team_id = mp.team_id
  end as won
) outcome
where t.is_public
  and t.status in ('registration', 'published', 'live', 'finished')
  and mp.team_id is not null
  and outcome.won is not null
group by tm.id, tm.name, m.tournament_id, t.title;

create or replace view public.v_hero_metrics
with (security_invoker = true)
as
select
  h.id as hero_id,
  h.dota_hero_id,
  h.name,
  h.localized_name,
  h.image_url,
  h.icon_url,
  m.tournament_id,
  t.title as tournament_name,
  count(*)::integer as games_played,
  count(*) filter (where outcome.won)::integer as wins,
  count(*) filter (where not outcome.won)::integer as losses,
  round(((count(*) filter (where outcome.won))::numeric / greatest(count(*), 1)) * 100, 2) as win_rate,
  coalesce(sum(mp.kills), 0)::integer as total_kills,
  coalesce(sum(mp.deaths), 0)::integer as total_deaths,
  coalesce(sum(mp.assists), 0)::integer as total_assists,
  round(avg(mp.kills), 2) as avg_kills,
  round(avg(mp.deaths), 2) as avg_deaths,
  round(avg(mp.assists), 2) as avg_assists,
  round((coalesce(sum(mp.kills), 0) + coalesce(sum(mp.assists), 0))::numeric
    / greatest(coalesce(sum(mp.deaths), 0), 1), 2) as kda,
  round(avg(mp.gold_per_min), 2) as avg_gpm,
  round(avg(mp.xp_per_min), 2) as avg_xpm,
  round(avg(mp.hero_damage), 2) as avg_hero_damage
from public.match_players mp
left join public.match_games mg on mg.id = mp.match_game_id
join public.matches m on m.id = coalesce(mg.match_id, mp.match_id)
join public.tournaments t on t.id = m.tournament_id
join public.heroes h on h.id = mp.hero_id
cross join lateral (
  select case
    when mg.id is null then mp.is_winner
    when mg.winner_team_id is null then null
    when mp.team_id is null then mp.is_winner
    else mg.winner_team_id = mp.team_id
  end as won
) outcome
where t.is_public
  and t.status in ('registration', 'published', 'live', 'finished')
  and mp.hero_id is not null
  and outcome.won is not null
group by h.id, h.dota_hero_id, h.name, h.localized_name, h.image_url, h.icon_url, m.tournament_id, t.title;

create or replace view public.v_tournament_metrics
with (security_invoker = true)
as
with public_players as (
  select
    m.tournament_id,
    t.title as tournament_name,
    coalesce(mp.match_game_id::text, mp.match_id::text) as game_key,
    coalesce(mg.duration_seconds, mp.duration_seconds) as duration_seconds,
    mp.team_id,
    mp.profile_id,
    mp.hero_id,
    mp.kills,
    mp.deaths,
    mp.assists
  from public.match_players mp
  left join public.match_games mg on mg.id = mp.match_game_id
  join public.matches m on m.id = coalesce(mg.match_id, mp.match_id)
  join public.tournaments t on t.id = m.tournament_id
  where t.is_public
    and t.status in ('registration', 'published', 'live', 'finished')
),
game_durations as (
  select
    tournament_id,
    game_key,
    max(duration_seconds) as duration_seconds
  from public_players
  group by tournament_id, game_key
)
select
  pp.tournament_id,
  pp.tournament_name,
  count(distinct pp.game_key)::integer as games_played,
  count(distinct pp.team_id)::integer as teams_count,
  count(distinct pp.profile_id)::integer as players_count,
  count(distinct pp.hero_id)::integer as heroes_picked_count,
  round(avg(gd.duration_seconds))::integer as avg_duration_seconds,
  coalesce(sum(pp.kills), 0)::integer as total_kills,
  coalesce(sum(pp.deaths), 0)::integer as total_deaths,
  coalesce(sum(pp.assists), 0)::integer as total_assists,
  round(coalesce(sum(pp.kills), 0)::numeric / greatest(count(distinct pp.game_key), 1), 2) as avg_kills_per_game,
  round((coalesce(sum(pp.kills), 0) + coalesce(sum(pp.assists), 0))::numeric
    / greatest(coalesce(sum(pp.deaths), 0), 1), 2) as avg_kda
from public_players pp
left join game_durations gd
  on gd.tournament_id = pp.tournament_id
 and gd.game_key = pp.game_key
group by pp.tournament_id, pp.tournament_name;

create or replace view public.public_match_import_status
with (security_invoker = true)
as
select
  mi.id,
  mi.match_id,
  mi.dota_match_id,
  mi.status,
  mi.created_at,
  mi.updated_at,
  mi.match_game_id,
  mi.error_code
from public.match_imports mi
join public.matches m on m.id = mi.match_id
join public.tournaments t on t.id = m.tournament_id
where t.is_public
  and t.status in ('registration', 'published', 'live', 'finished');
