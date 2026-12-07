-- #158: the hero catalog records where each hero came from, when it was last confirmed and whether the source still
-- lists it.
--
-- A hero the source no longer lists is deactivated, never deleted: imported players and drafts keep pointing at it.
-- Lookups offer only active heroes; analytics over past games still show inactive ones.

alter table public.heroes
  add column if not exists is_active boolean not null default true,
  add column if not exists source text not null default 'opendota',
  add column if not exists last_synced_at timestamptz;

alter table public.heroes
  drop constraint if exists heroes_source_check;
alter table public.heroes
  add constraint heroes_source_check check (source in ('opendota', 'opendota_cache'));

-- Rows from earlier syncs were confirmed when they were last written.
update public.heroes set last_synced_at = updated_at where last_synced_at is null;

comment on column public.heroes.is_active is 'False once the source no longer lists the hero (#158).';
comment on column public.heroes.source is
  'opendota: the live OpenDota /heroes list; opendota_cache: the same list from the replay raw cache.';
comment on column public.heroes.last_synced_at is 'When a sync last confirmed this hero.';
