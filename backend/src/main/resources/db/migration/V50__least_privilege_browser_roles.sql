-- #145: browser roles (anon, authenticated) get only what an RLS policy or the browser needs.
--
-- The frontend uses Supabase only for sign-in and storage; every page reads through Spring, which connects as the
-- migration owner. So the grants below matter to anyone who holds the public anon key and calls PostgREST directly.
-- DatabasePolicyIntegrationTest keeps the inventory of what remains and fails when something new appears.

-- 1. Functions -------------------------------------------------------------------------------------------------------

-- Postgres grants EXECUTE on every new function to PUBLIC. Nothing in private is meant to be called by a browser.
revoke execute on all functions in schema private from public, anon, authenticated;
revoke execute on function public.set_updated_at() from public, anon, authenticated;
revoke execute on function public.validate_tournament_group_team_assignment() from public, anon, authenticated;

-- The backend role owns these functions; Supabase's service role keeps what it had through PUBLIC.
grant execute on all functions in schema private to service_role;
grant execute on function public.set_updated_at() to service_role;
grant execute on function public.validate_tournament_group_team_assignment() to service_role;

-- RLS policies call these helpers as the querying role, so that role needs EXECUTE (not USAGE on the schema: a policy
-- stores the function itself, not its name). They are SECURITY DEFINER with a fixed search_path and only answer
-- yes or no about the caller.
--   anon: the public read policies on tournaments, registrations, groups, staff, matches, games, players and imports.
grant execute on function private.can_read_tournament(uuid) to anon, authenticated;
grant execute on function private.can_read_match(uuid) to anon, authenticated;
grant execute on function private.can_read_match_game(uuid) to anon, authenticated;
grant execute on function private.can_read_registration(uuid) to anon, authenticated;
grant execute on function private.can_manage_tournament(uuid) to anon, authenticated;
grant execute on function private.is_team_captain(uuid) to anon, authenticated;
grant execute on function private.is_active_team_member(uuid) to anon, authenticated;
grant execute on function private.current_profile_id() to anon, authenticated;
--   authenticated only: officials, admins and organizers in the signed-in policies, and the storage.objects policies.
grant execute on function private.can_officiate_tournament(uuid) to authenticated;
grant execute on function private.can_officiate_match(uuid) to authenticated;
grant execute on function private.can_officiate_match_game(uuid) to authenticated;
grant execute on function private.is_admin() to authenticated;
grant execute on function private.is_organizer() to authenticated;
grant execute on function private.storage_profile_avatar_owner(text) to authenticated;
grant execute on function private.storage_team_asset_owner(text) to authenticated;

-- Not granted to any browser role: refresh_dotaops_analytics, write_audit_log, the Steam and profile helpers, and the
-- trigger functions (a trigger runs its function without checking the caller's EXECUTE).

-- No browser role needs to name anything in private, so it loses USAGE (anon never had it).
revoke usage on schema private from public, anon, authenticated;

-- New functions start without EXECUTE for PUBLIC, anon or authenticated; a migration that wants a browser role to call
-- one grants it explicitly. The PUBLIC default is global, so it is revoked without "in schema".
alter default privileges revoke execute on functions from public;
alter default privileges in schema public revoke execute on functions from anon, authenticated;
alter default privileges in schema private revoke execute on functions from anon, authenticated;

-- 2. Tables ----------------------------------------------------------------------------------------------------------

-- TRUNCATE ignores RLS; REFERENCES and TRIGGER are never needed by a browser. V35 already took INSERT, UPDATE and
-- DELETE.
revoke truncate, references, trigger on all tables in schema public from anon, authenticated;
alter default privileges in schema public revoke truncate, references, trigger on tables from anon, authenticated;

-- anon has no policy on these tables, so it read no rows; it now has no grant either.
revoke select on public.notification_outbox from anon;
revoke select on public.profile_external_accounts from anon;
revoke select on public.team_join_requests from anon;
revoke select on public.match_import_events from anon;

-- anon reads only the public columns. Left out: the auth user link, the platform role and sync bookkeeping of
-- profiles; who created a team; captains' notes on manual players; group settings; who requested an import and the
-- provider's error text.
revoke select on public.profiles from anon;
grant select (
  id, nickname, display_name, steam_id, avatar_url, avatar_path, bio, country_code, opendota_account_id,
  created_at, updated_at
) on public.profiles to anon;

revoke select on public.teams from anon;
grant select (
  id, name, tag, slug, captain_profile_id, region, logo_url, logo_path, banner_url, banner_path, description,
  opendota_team_id, disbanded_at, created_at, updated_at
) on public.teams to anon;

revoke select on public.team_manual_players from anon;
grant select (id, team_id, display_name, nickname, created_at, updated_at) on public.team_manual_players to anon;

revoke select on public.tournament_registration_members from anon;
grant select (
  id, registration_id, profile_id, team_member_id, manual_player_id, manual_display_name, manual_nickname,
  member_role, is_starter, created_at, updated_at
) on public.tournament_registration_members to anon;

revoke select on public.tournament_groups from anon;
grant select (id, tournament_id, name, sort_order, created_at, updated_at) on public.tournament_groups to anon;

revoke select (requested_by, error_message) on public.match_imports from anon;

-- Kept on purpose:
--   * team_members of active teams, former members included: team pages list former players (6 December 2026
--     amendment of the public contract). Rows of disbanded teams stay hidden by the policy.
--   * catalogs (heroes, items, abilities, patches) and the analytics tables of readable matches.
--   * the column grants of tournaments, tournament_registrations and matches from V45, and of match_games and
--     match_players from V23.
