-- #149: signed-in browsers read the same public columns as anon (V50).
--
-- The policies on these tables let any signed-in user read every row anon can, so the private columns would reach
-- anyone with an account. The frontend reads them only through Spring, which connects as the migration owner, so
-- nothing in the app loses data. RLS policies keep working: a policy does not need column grants on its own table.

revoke select on public.profiles from authenticated;
grant select (
  id, nickname, display_name, steam_id, avatar_url, avatar_path, bio, country_code, opendota_account_id,
  created_at, updated_at
) on public.profiles to authenticated;

revoke select on public.teams from authenticated;
grant select (
  id, name, tag, slug, captain_profile_id, region, logo_url, logo_path, banner_url, banner_path, description,
  opendota_team_id, disbanded_at, created_at, updated_at
) on public.teams to authenticated;

revoke select on public.team_manual_players from authenticated;
grant select (id, team_id, display_name, nickname, created_at, updated_at) on public.team_manual_players to authenticated;

revoke select on public.tournament_registration_members from authenticated;
grant select (
  id, registration_id, profile_id, team_member_id, manual_player_id, manual_display_name, manual_nickname,
  member_role, is_starter, created_at, updated_at
) on public.tournament_registration_members to authenticated;

revoke select on public.tournament_groups from authenticated;
grant select (id, tournament_id, name, sort_order, created_at, updated_at) on public.tournament_groups to authenticated;

-- Kept for authenticated, unlike anon: their own notifications, external accounts and join requests, and the imports
-- they requested, each limited to the user's rows by its policy.
