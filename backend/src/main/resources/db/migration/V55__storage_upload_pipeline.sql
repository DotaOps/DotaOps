-- 41. Konsolidiraj in utrdi storage upload pipeline (#180).
--
-- Avatars, team logos and team banners are uploaded only through signed upload URLs that the backend creates with
-- the service key, and they are referenced only after the backend has checked the object (docs/backend-storage-upload-api.md).
-- Every upload gets its own path, <name>-<uuid>.<ext>, so an upload never replaces the object a row references.

-- 1. The paths may carry the upload's UUID. The fixed names from before stay valid for rows that already use them.
alter table public.profiles
  drop constraint if exists profiles_avatar_path_format;
alter table public.profiles
  add constraint profiles_avatar_path_format
  check (
    avatar_path is null
    or avatar_path ~ '^profiles/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}/avatar(-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12})?\.(png|jpg|jpeg|webp)$'
  );

alter table public.teams
  drop constraint if exists teams_logo_path_format;
alter table public.teams
  add constraint teams_logo_path_format
  check (
    logo_path is null
    or logo_path ~ '^teams/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}/logo(-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12})?\.(png|jpg|jpeg|webp)$'
  );

alter table public.teams
  drop constraint if exists teams_banner_path_format;
alter table public.teams
  add constraint teams_banner_path_format
  check (
    banner_path is null
    or banner_path ~ '^teams/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}/banner(-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12})?\.(png|jpg|jpeg|webp)$'
  );

comment on column public.profiles.avatar_path is
  'Object path of the current avatar in the avatars bucket. Set only by the backend after it checked the upload.';
comment on column public.teams.logo_path is
  'Object path of the current team logo in the team-assets bucket. Set only by the backend after it checked the upload.';
comment on column public.teams.banner_path is
  'Object path of the current team banner in the team-assets bucket. Set only by the backend after it checked the upload.';

-- 2. Browsers no longer write to these buckets with their own session, so no storage.objects policy is needed:
--    a signed upload URL works without one, and the backend reads and deletes with the service key. Without the
--    insert and update policies a signed-in user can no longer overwrite a checked image with other bytes. Without
--    the read policies nobody can list other users' objects through the API; public URLs keep working, because the
--    buckets are public.
do $$
begin
  if to_regclass('storage.objects') is not null then
    execute 'drop policy if exists "dotaops avatars public read" on storage.objects';
    execute 'drop policy if exists "dotaops avatars owner insert" on storage.objects';
    execute 'drop policy if exists "dotaops avatars owner update" on storage.objects';
    execute 'drop policy if exists "dotaops avatars owner delete" on storage.objects';
    execute 'drop policy if exists "dotaops team assets public read" on storage.objects';
    execute 'drop policy if exists "dotaops team assets captain insert" on storage.objects';
    execute 'drop policy if exists "dotaops team assets captain update" on storage.objects';
    execute 'drop policy if exists "dotaops team assets captain delete" on storage.objects';
  end if;
end $$;

-- 3. The policies' ownership helpers have no other use.
drop function if exists private.storage_profile_avatar_owner(text);
drop function if exists private.storage_team_asset_owner(text);
