-- The browser keeps row-level checks from V40 and receives only published fields.
-- Spring JDBC still reads protected fields for authorized tournament workflows.
revoke select on public.tournaments, public.tournament_registrations, public.matches
from public, anon, authenticated;

grant select (
  id, slug, title, status, format, organizer_profile_id, description, rules, prize_pool,
  max_teams, starts_at, ends_at, registration_opens_at, registration_closes_at,
  check_in_opens_at, check_in_closes_at, is_public, timezone, published_at, image_url,
  created_at, updated_at
) on public.tournaments to anon, authenticated;

grant select (id, tournament_id, team_id, status, seed_number)
on public.tournament_registrations to anon, authenticated;

grant select (
  id, tournament_id, group_id, round_name, round_number, bracket_position, stage_name,
  series_number, status, scheduled_at, started_at, finished_at, cancelled_at, best_of,
  team_a_id, team_b_id, score_a, score_b, winner_team_id, dota_match_id, created_at, updated_at
) on public.matches to anon, authenticated;

alter table public.tournaments alter column is_public set default false;
