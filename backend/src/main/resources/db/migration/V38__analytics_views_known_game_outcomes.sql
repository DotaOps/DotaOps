-- Player, team and hero analytics count a player row only when its game has a known outcome, and take the
-- outcome from the game's winner instead of each row's own is_winner flag.
--
-- Before: a team won a game when any one of its player rows said is_winner, so a single inconsistent row turned a
-- loss into a win; and a game without a winner (an unfinished or failed import) still counted as a game played,
-- shrinking the win rate. The analytics plan (section 7, "Unknown winner") leaves such a game out of games, wins
-- and losses.
--
-- Outcome of a player row, in order:
--   1. a row without a game (legacy match-level import): its is_winner;
--   2. a game without a winner: unknown, so the row is left out;
--   3. a player without a local team: its is_winner;
--   4. otherwise: whether the player's team is the game's winner.
-- Rows with an unknown outcome are left out of every column, including the K/D/A totals.
--
-- Changed: mv_player_metrics, mv_team_metrics, mv_hero_metrics and their plain twins v_player_metrics,
-- v_team_metrics, v_hero_metrics. The columns stay the same. The tournament views count series and games
-- structurally and are unchanged. The backend's AnalyticsRepository queries do not read these views.

drop materialized view if exists public.mv_player_metrics;
drop materialized view if exists public.mv_team_metrics;
drop materialized view if exists public.mv_hero_metrics;

create materialized view public.mv_player_metrics as
select
  mp.profile_id,
  m.tournament_id,
  t.is_public,
  count(*)::integer as games_played,
  count(*) filter (where outcome.won)::integer as wins,
  count(*) filter (where not outcome.won)::integer as losses,
  sum(mp.kills)::integer as kills,
  sum(mp.deaths)::integer as deaths,
  sum(mp.assists)::integer as assists,
  round(
    case
      when sum(mp.deaths) = 0 then sum(mp.kills + mp.assists)::numeric
      else sum(mp.kills + mp.assists)::numeric / nullif(sum(mp.deaths), 0)
    end,
    2
  ) as kda,
  round((count(*) filter (where outcome.won)::numeric / nullif(count(*), 0)) * 100, 2) as win_rate,
  round(avg(coalesce(mg.duration_seconds, mp.duration_seconds)))::integer as avg_duration_seconds,
  now() as refreshed_at
from public.match_players mp
left join public.match_games mg on mg.id = mp.match_game_id
join public.matches m on m.id = coalesce(mg.match_id, mp.match_id)
join public.tournaments t on t.id = m.tournament_id
cross join lateral (
  select case
    when mg.id is null then mp.is_winner
    when mg.winner_team_id is null then null
    when mp.team_id is null then mp.is_winner
    else mg.winner_team_id = mp.team_id
  end as won
) outcome
where mp.profile_id is not null
  and outcome.won is not null
group by mp.profile_id, m.tournament_id, t.is_public;

create materialized view public.mv_team_metrics as
select
  mp.team_id,
  m.tournament_id,
  t.is_public,
  count(distinct coalesce('game:' || mp.match_game_id::text, 'legacy-match:' || mp.match_id::text))::integer as games_played,
  count(distinct coalesce('game:' || mp.match_game_id::text, 'legacy-match:' || mp.match_id::text))
    filter (where outcome.won)::integer as wins,
  sum(mp.kills)::integer as kills,
  sum(mp.deaths)::integer as deaths,
  sum(mp.assists)::integer as assists,
  round(
    case
      when sum(mp.deaths) = 0 then sum(mp.kills + mp.assists)::numeric
      else sum(mp.kills + mp.assists)::numeric / nullif(sum(mp.deaths), 0)
    end,
    2
  ) as kda,
  round(
    (count(distinct coalesce('game:' || mp.match_game_id::text, 'legacy-match:' || mp.match_id::text))
      filter (where outcome.won)::numeric
      / nullif(count(distinct coalesce('game:' || mp.match_game_id::text, 'legacy-match:' || mp.match_id::text)), 0)) * 100,
    2
  ) as win_rate,
  now() as refreshed_at
from public.match_players mp
left join public.match_games mg on mg.id = mp.match_game_id
join public.matches m on m.id = coalesce(mg.match_id, mp.match_id)
join public.tournaments t on t.id = m.tournament_id
cross join lateral (
  select case
    when mg.id is null then mp.is_winner
    when mg.winner_team_id is null then null
    else mg.winner_team_id = mp.team_id
  end as won
) outcome
where mp.team_id is not null
  and outcome.won is not null
group by mp.team_id, m.tournament_id, t.is_public;

create materialized view public.mv_hero_metrics as
select
  mp.hero_id,
  m.tournament_id,
  t.is_public,
  count(*)::integer as picks,
  count(*) filter (where outcome.won)::integer as wins,
  round((count(*) filter (where outcome.won)::numeric / nullif(count(*), 0)) * 100, 2) as win_rate,
  round(
    avg(
      case
        when mp.deaths = 0 then (mp.kills + mp.assists)::numeric
        else (mp.kills + mp.assists)::numeric / nullif(mp.deaths, 0)
      end
    ),
    2
  ) as avg_kda,
  now() as refreshed_at
from public.match_players mp
left join public.match_games mg on mg.id = mp.match_game_id
join public.matches m on m.id = coalesce(mg.match_id, mp.match_id)
join public.tournaments t on t.id = m.tournament_id
cross join lateral (
  select case
    when mg.id is null then mp.is_winner
    when mg.winner_team_id is null then null
    when mp.team_id is null then mp.is_winner
    else mg.winner_team_id = mp.team_id
  end as won
) outcome
where mp.hero_id is not null
  and outcome.won is not null
group by mp.hero_id, m.tournament_id, t.is_public;

create unique index mv_player_metrics_unique_idx
  on public.mv_player_metrics(profile_id, tournament_id);
create unique index mv_team_metrics_unique_idx
  on public.mv_team_metrics(team_id, tournament_id);
create unique index mv_hero_metrics_unique_idx
  on public.mv_hero_metrics(hero_id, tournament_id);

-- As in V2: the materialized views are for the backend only.
revoke all on public.mv_player_metrics, public.mv_team_metrics, public.mv_hero_metrics from anon, authenticated;
grant select on public.mv_player_metrics, public.mv_team_metrics, public.mv_hero_metrics to service_role;

comment on materialized view public.mv_player_metrics is
  'Per profile and tournament, over player rows whose game has a known outcome (V38).';
comment on materialized view public.mv_team_metrics is
  'Per team and tournament, over games with a known winner; a win is the game''s winner, not a row flag (V38).';
comment on materialized view public.mv_hero_metrics is
  'Per hero and tournament, over player rows whose game has a known outcome (V38).';

-- The plain views keep their columns and grants (create or replace).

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
  and mp.hero_id is not null
  and outcome.won is not null
group by h.id, h.dota_hero_id, h.name, h.localized_name, h.image_url, h.icon_url, m.tournament_id, t.title;
