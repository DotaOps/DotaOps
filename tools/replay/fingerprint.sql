-- Fingerprint of the replayed season (docs/how-to/hosted-demo.md, "Prove the hosted load").
--
-- Read-only. Prints one row per table: the row count and an MD5 over the replay's business columns, in a fixed
-- order. Generated ids, timestamps of the load and raw provenance are left out, so two databases loaded from the same
-- manifest, cache and backend version give the same fingerprint. Run it on the local database that passed
-- recompute_db.py and recompute_advanced.py and on the hosted demo: equal fingerprints carry those checks over to the
-- hosted copy without pointing the recompute scripts (no TLS) at it.
--
-- Run it right after the replay, before anyone imports their own games: the views (mv_*) then hold only the replay.
-- Works in psql and in the Supabase SQL editor.

set timezone = 'UTC';

with fingerprint_config as (
  select 'refreshed_at'::text as refresh_column
),
replay_tournaments as (
  select id, slug from public.tournaments where settings->>'dataset' like 'replay:%'
),
replay_matches as (
  select m.* from public.matches m join replay_tournaments t on t.id = m.tournament_id
),
replay_games as (
  select g.* from public.match_games g join replay_matches m on m.id = g.match_id
),
replay_teams as (
  select * from public.teams where opendota_team_id is not null
)
select 'tournaments' as part, count(*) as row_count,
       md5(coalesce(string_agg(row(t.slug, t.title, t.status, t.format, t.starts_at, t.ends_at, t.is_public,
                                   t.settings->>'dataset')::text, '|' order by t.slug), '')) as fingerprint
from public.tournaments t join replay_tournaments r on r.id = t.id
union all
select 'series', count(*),
       md5(coalesce(string_agg(row(m.id, m.stage_name, m.round_name, m.round_number, m.best_of, m.status, m.team_a_id,
                                   m.team_b_id, m.score_a, m.score_b, m.winner_team_id, m.started_at)::text,
                               '|' order by m.id), ''))
from replay_matches m
union all
select 'games', count(*),
       md5(coalesce(string_agg(row(g.dota_match_id, g.match_id, g.game_number, g.status, g.import_status,
                                   g.radiant_team_id, g.dire_team_id, g.winner_team_id, g.winner_side, g.radiant_win,
                                   g.duration_seconds, g.started_at, g.radiant_score, g.dire_score, g.side_source,
                                   g.opendota_parse_version, g.analytics_normalizer_version,
                                   g.first_blood_seconds)::text, '|' order by g.dota_match_id), ''))
from replay_games g
union all
select 'player_rows', count(*),
       md5(coalesce(string_agg(row(g.dota_match_id, p.player_slot, p.profile_id, p.team_id, p.dota_account_id,
                                   p.dota_hero_id, p.team_side, p.is_radiant, p.is_winner, p.kills, p.deaths,
                                   p.assists, p.last_hits, p.denies, p.gold_per_min, p.xp_per_min, p.net_worth,
                                   p.hero_damage, p.tower_damage, p.hero_healing, p.level, p.lane_role, p.items,
                                   p.benchmarks, p.position, p.position_confidence, p.lane, p.is_roaming,
                                   p.last_hits_10, p.denies_10, p.gold_10, p.xp_10, p.lane_efficiency_pct,
                                   p.observers_placed, p.sentries_placed, p.observers_killed, p.sentries_killed,
                                   p.camps_stacked, p.stun_seconds, p.teamfight_participation, p.tower_kills,
                                   p.roshan_kills, p.firstblood_claimed)::text,
                               '|' order by g.dota_match_id, p.player_slot), ''))
from public.match_players p join replay_games g on g.id = p.match_game_id
union all
select 'draft', count(*),
       md5(coalesce(string_agg(row(g.dota_match_id, d.draft_order, d.is_pick, d.team_side, d.dota_hero_id)::text,
                               '|' order by g.dota_match_id, d.draft_order), ''))
from public.match_game_draft d join replay_games g on g.id = d.match_game_id
union all
select 'objectives', count(*),
       md5(coalesce(string_agg(row(g.dota_match_id, o.seq, o.time_seconds, o.objective, o.team_side, o.player_slot,
                                   o.detail)::text, '|' order by g.dota_match_id, o.seq), ''))
from public.match_game_objectives o join replay_games g on g.id = o.match_game_id
union all
select 'teams', count(*),
       md5(coalesce(string_agg(row(t.id, t.opendota_team_id, t.name, t.tag, t.slug, t.captain_profile_id)::text,
                               '|' order by t.opendota_team_id), ''))
from replay_teams t
union all
select 'memberships', count(*),
       md5(coalesce(string_agg(row(tm.team_id, tm.profile_id, tm.member_role, tm.is_active, tm.joined_at,
                                   tm.left_at)::text, '|' order by tm.team_id, tm.profile_id, tm.joined_at), ''))
from public.team_members tm join replay_teams t on t.id = tm.team_id
union all
select 'pro_profiles', count(*),
       md5(coalesce(string_agg(row(p.id, p.nickname, p.display_name, p.role, p.opendota_account_id)::text,
                               '|' order by p.opendota_account_id), ''))
-- The replay's players are the profiles on the replayed games' player rows; a later Steam login is not one of them.
from public.profiles p
where p.id in (select mp.profile_id from public.match_players mp join replay_games g on g.id = mp.match_game_id)
union all
-- The V42 game-page data (public analytics phase 1): the patch and both curves per game, then the per-minute series,
-- kills and teamfights, and the catalogs the replay syncs from the cache.
select 'game_curves', count(*),
       md5(coalesce(string_agg(row(g.dota_match_id, g.patch_id, g.radiant_gold_adv, g.radiant_xp_adv)::text,
                               '|' order by g.dota_match_id), ''))
from replay_games g
union all
select 'player_timelines', count(*),
       md5(coalesce(string_agg(row(g.dota_match_id, t.player_slot, t.gold_t, t.xp_t, t.lh_t, t.dn_t, t.purchase_times,
                                   t.purchase_item_keys, t.ability_upgrade_ids)::text,
                               '|' order by g.dota_match_id, t.player_slot), ''))
from public.match_player_timelines t join replay_games g on g.id = t.match_game_id
union all
select 'kills', count(*),
       md5(coalesce(string_agg(row(g.dota_match_id, k.seq, k.time_seconds, k.killer_slot, k.victim_slot)::text,
                               '|' order by g.dota_match_id, k.seq), ''))
from public.match_game_kills k join replay_games g on g.id = k.match_game_id
union all
select 'teamfights', count(*),
       md5(coalesce(string_agg(row(g.dota_match_id, f.seq, f.start_seconds, f.end_seconds, f.last_death_seconds,
                                   f.deaths, f.radiant_gold_delta, f.dire_gold_delta, f.radiant_xp_delta,
                                   f.dire_xp_delta)::text, '|' order by g.dota_match_id, f.seq), ''))
from public.match_game_teamfights f join replay_games g on g.id = f.match_game_id
union all
select 'heroes', count(*),
       md5(coalesce(string_agg(row(h.dota_hero_id, h.name, h.localized_name, h.slug, h.primary_attr, h.attack_type,
                                   h.roles)::text, '|' order by h.dota_hero_id), ''))
from public.heroes h
union all
select 'items', count(*),
       md5(coalesce(string_agg(row(i.dota_item_id, i.key, i.name, i.cost)::text, '|' order by i.dota_item_id), ''))
from public.items i
union all
select 'abilities', count(*),
       md5(coalesce(string_agg(row(a.dota_ability_id, a.key, a.name, a.is_talent)::text, '|' order by a.dota_ability_id),
                    ''))
from public.abilities a
union all
select 'patches', count(*),
       md5(coalesce(string_agg(row(p.dota_patch_id, p.name, p.released_at)::text, '|' order by p.dota_patch_id), ''))
from public.patches p
union all
-- The views: every column except refreshed_at; heroes by their Dota id, because heroes.id is generated per database.
select 'mv_team_metrics', count(*), md5(coalesce(string_agg(r, '|' order by r), ''))
from (select (to_jsonb(v) - cfg.refresh_column)::text as r
      from public.mv_team_metrics v cross join fingerprint_config cfg) x
union all
select 'mv_player_metrics', count(*), md5(coalesce(string_agg(r, '|' order by r), ''))
from (select (to_jsonb(v) - cfg.refresh_column)::text as r
      from public.mv_player_metrics v cross join fingerprint_config cfg) x
union all
select 'mv_tournament_metrics', count(*), md5(coalesce(string_agg(r, '|' order by r), ''))
from (select (to_jsonb(v) - cfg.refresh_column)::text as r
      from public.mv_tournament_metrics v cross join fingerprint_config cfg) x
union all
select 'mv_hero_metrics', count(*), md5(coalesce(string_agg(r, '|' order by r), ''))
from (select (to_jsonb(v) - cfg.refresh_column - 'hero_id'
              || jsonb_build_object('dota_hero_id', h.dota_hero_id))::text as r
      from public.mv_hero_metrics v left join public.heroes h on h.id = v.hero_id
      cross join fingerprint_config cfg) x;
