-- Browser roles no longer read a profile's Steam id or OpenDota account id.
--
-- V50 and V51 left steam_id and opendota_account_id in the column list of public.profiles for anon and
-- authenticated, and the policy "profiles are publicly readable" allows every row. Anyone with the public key could
-- therefore list both ids of every profile through the data API, although the Spring API returns them only to their
-- owner. The frontend reads profiles only through Spring, which connects as the migration owner. No row policy
-- reads the two columns, and the functions that do (private.upsert_steam_profile and the other Steam helpers) are
-- security definer, so nothing in the app loses data.
--
-- Each role's whole grant is replaced, as in V50 and V51, so the result is the same whether a database holds a table
-- grant or a column grant on public.profiles.

revoke select on public.profiles from anon;
grant select (
  id, nickname, display_name, avatar_url, avatar_path, bio, country_code, created_at, updated_at
) on public.profiles to anon;

revoke select on public.profiles from authenticated;
grant select (
  id, nickname, display_name, avatar_url, avatar_path, bio, country_code, created_at, updated_at
) on public.profiles to authenticated;
