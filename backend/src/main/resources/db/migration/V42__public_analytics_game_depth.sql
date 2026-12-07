-- Public analytics, phase 1 (docs/public-analytics-plan.md, section 6): the data the public game page needs.
--
-- Catalogs from the OpenDota constants (items, abilities, patches), the per-minute advantage curves and patch on
-- match_games, a per-player timeline and build row, and kill and teamfight events. The rules of V39 hold: the
-- importer writes every value inside the import transaction (normalizer version 3), every value is null or absent
-- for an unparsed game, and a provider value outside its valid range is stored as null. Item, ability and patch ids
-- carry no foreign key, so an id that the catalog does not know yet is kept and shown as unknown.

-- Catalogs --------------------------------------------------------------------------------------------------------

create table if not exists public.items (
  dota_item_id integer primary key check (dota_item_id > 0),
  key text not null unique check (key ~ '^[a-z0-9_]{1,80}$'),
  name text check (name is null or length(name) between 1 and 120),
  cost integer check (cost is null or cost >= 0),
  image_url text check (image_url is null or image_url ~ '^https://'),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);

create table if not exists public.abilities (
  dota_ability_id integer primary key check (dota_ability_id > 0),
  key text not null unique check (key ~ '^[a-z0-9_]{1,120}$'),
  name text check (name is null or length(name) between 1 and 200),
  is_talent boolean not null default false,
  image_url text check (image_url is null or image_url ~ '^https://'),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);

create table if not exists public.patches (
  dota_patch_id integer primary key check (dota_patch_id >= 0),
  name text not null unique check (length(name) between 1 and 20),
  released_at timestamptz,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);

create trigger items_set_updated_at
before update on public.items
for each row execute function public.set_updated_at();

create trigger abilities_set_updated_at
before update on public.abilities
for each row execute function public.set_updated_at();

create trigger patches_set_updated_at
before update on public.patches
for each row execute function public.set_updated_at();

-- Game level: the patch and the Radiant gold and XP advantage, one value per game minute. -------------------------

alter table public.match_games
  add column if not exists patch_id integer,
  add column if not exists radiant_gold_adv integer[],
  add column if not exists radiant_xp_adv integer[];

alter table public.match_games
  add constraint match_games_patch_id_check check (patch_id is null or patch_id >= 0),
  add constraint match_games_advantage_curves_check check (
    (radiant_gold_adv is null
      or (array_ndims(radiant_gold_adv) = 1 and cardinality(radiant_gold_adv) <= 600
        and array_position(radiant_gold_adv, null) is null))
    and (radiant_xp_adv is null
      or (array_ndims(radiant_xp_adv) = 1 and cardinality(radiant_xp_adv) <= 600
        and array_position(radiant_xp_adv, null) is null)));

create index if not exists match_games_patch_id_idx
  on public.match_games(patch_id)
  where patch_id is not null;

-- Player level: per-minute series and the build, one row per player of a parsed game. ------------------------------

create table if not exists public.match_player_timelines (
  match_player_id uuid primary key references public.match_players(id) on delete cascade,
  match_game_id uuid not null references public.match_games(id) on delete cascade,
  player_slot integer not null check (player_slot between 0 and 255),
  -- OpenDota gold_t: total gold earned by the start of each minute (index 0 is the horn); it never falls, so it is
  -- not net worth. radiant_gold_adv is the Radiant sum of gold_t minus the Dire sum.
  gold_t integer[],
  xp_t integer[],
  lh_t integer[],
  dn_t integer[],
  -- purchase_log as two parallel arrays, in time order: seconds from the horn (negative before it) and item key.
  purchase_times integer[],
  purchase_item_keys text[],
  -- ability_upgrades_arr: the ability id learned at each level, in order.
  ability_upgrade_ids integer[],
  created_at timestamptz not null default now(),
  unique (match_game_id, player_slot),
  constraint match_player_timelines_series_check check (
    (gold_t is null or (array_ndims(gold_t) = 1 and cardinality(gold_t) <= 600 and array_position(gold_t, null) is null))
    and (xp_t is null or (array_ndims(xp_t) = 1 and cardinality(xp_t) <= 600 and array_position(xp_t, null) is null))
    and (lh_t is null or (array_ndims(lh_t) = 1 and cardinality(lh_t) <= 600 and array_position(lh_t, null) is null))
    and (dn_t is null or (array_ndims(dn_t) = 1 and cardinality(dn_t) <= 600 and array_position(dn_t, null) is null))),
  constraint match_player_timelines_purchases_check check (
    (purchase_times is null) = (purchase_item_keys is null)
    and (purchase_times is null
      or (array_ndims(purchase_times) = 1 and cardinality(purchase_times) = cardinality(purchase_item_keys)
        and cardinality(purchase_times) <= 1000
        and array_position(purchase_times, null) is null
        and array_position(purchase_item_keys, null) is null))),
  constraint match_player_timelines_abilities_check check (
    ability_upgrade_ids is null
    or (array_ndims(ability_upgrade_ids) = 1 and cardinality(ability_upgrade_ids) <= 50
      and array_position(ability_upgrade_ids, null) is null))
);

-- Events: hero kills and OpenDota teamfights, filtered by time on the game page. -----------------------------------

create table if not exists public.match_game_kills (
  id uuid primary key default gen_random_uuid(),
  match_game_id uuid not null references public.match_games(id) on delete cascade,
  seq smallint not null check (seq >= 0),
  time_seconds integer not null check (time_seconds between -600 and 36000),
  killer_slot integer not null check (killer_slot between 0 and 255),
  -- The slot of the player whose hero died; null when the hero name matches no player of the game.
  victim_slot integer check (victim_slot is null or victim_slot between 0 and 255),
  created_at timestamptz not null default now(),
  unique (match_game_id, seq)
);

create index if not exists match_game_kills_time_idx on public.match_game_kills(match_game_id, time_seconds);

create table if not exists public.match_game_teamfights (
  id uuid primary key default gen_random_uuid(),
  match_game_id uuid not null references public.match_games(id) on delete cascade,
  seq smallint not null check (seq >= 0),
  start_seconds integer not null check (start_seconds between -600 and 36000),
  end_seconds integer not null check (end_seconds between -600 and 36000),
  last_death_seconds integer check (last_death_seconds is null or last_death_seconds between -600 and 36000),
  deaths integer not null check (deaths >= 0),
  -- Sums over each side's five players of OpenDota's per-player gold_delta and xp_delta for the fight.
  radiant_gold_delta integer,
  dire_gold_delta integer,
  radiant_xp_delta integer,
  dire_xp_delta integer,
  created_at timestamptz not null default now(),
  unique (match_game_id, seq),
  constraint match_game_teamfights_order_check check (end_seconds >= start_seconds)
);

-- Read rules -------------------------------------------------------------------------------------------------------

alter table public.items enable row level security;
alter table public.abilities enable row level security;
alter table public.patches enable row level security;
alter table public.match_player_timelines enable row level security;
alter table public.match_game_kills enable row level security;
alter table public.match_game_teamfights enable row level security;

-- The catalogs are reference data, readable like heroes; only the backend writes them.
create policy "items are publicly readable"
on public.items for select
to anon, authenticated
using (true);

create policy "abilities are publicly readable"
on public.abilities for select
to anon, authenticated
using (true);

create policy "patches are publicly readable"
on public.patches for select
to anon, authenticated
using (true);

-- The game facts have the read rule of match_games.
create policy "player timelines are readable with match"
on public.match_player_timelines for select
to anon, authenticated
using (exists (
  select 1 from public.match_games mg
  where mg.id = match_player_timelines.match_game_id
    and private.can_read_match(mg.match_id)));

create policy "match kills are readable with match"
on public.match_game_kills for select
to anon, authenticated
using (exists (
  select 1 from public.match_games mg
  where mg.id = match_game_kills.match_game_id
    and private.can_read_match(mg.match_id)));

create policy "match teamfights are readable with match"
on public.match_game_teamfights for select
to anon, authenticated
using (exists (
  select 1 from public.match_games mg
  where mg.id = match_game_teamfights.match_game_id
    and private.can_read_match(mg.match_id)));

revoke insert, update, delete, truncate on table
  public.items, public.abilities, public.patches,
  public.match_player_timelines, public.match_game_kills, public.match_game_teamfights
  from public, anon, authenticated;

grant select on table
  public.items, public.abilities, public.patches,
  public.match_player_timelines, public.match_game_kills, public.match_game_teamfights
  to anon, authenticated;

grant select (patch_id, radiant_gold_adv, radiant_xp_adv) on public.match_games to anon, authenticated;
