-- DotaOps demo seed for local/dev/demo databases only.
-- DO NOT RUN ON PRODUCTION without explicit approval.
-- This file contains synthetic demo data under @dotaops.local and no secrets.
-- Preferred entry point: scripts/seed-demo.ps1 -ConfirmDemoSeed

begin;

create or replace function pg_temp.demo_uuid(seed text)
returns uuid
language sql
immutable
as $$
  select (
    substr(md5(seed), 1, 8) || '-' ||
    substr(md5(seed), 9, 4) || '-' ||
    substr(md5(seed), 13, 4) || '-' ||
    substr(md5(seed), 17, 4) || '-' ||
    substr(md5(seed), 21, 12)
  )::uuid
$$;

-- One row of shared keys for this transaction only.
create temporary table demo_keys on commit drop as
select
  'organizer'::text as organizer_role,
  'player'::text as player_role,
  'radiant-wolves'::text as wolves,
  'dire-ravens'::text as ravens,
  'ancient-titans'::text as titans,
  'roshan-hunters'::text as hunters,
  'midlane-mages'::text as mages,
  'rune-raiders'::text as raiders,
  'approved'::text as approved,
  'pending'::text as pending,
  'rejected'::text as rejected,
  -- Players and positions
  'player-01'::text as wolves_captain,
  'player-07'::text as ravens_mid,
  'carry'::text as carry_role,
  'offlane'::text as offlane_role,
  'support'::text as support_role,
  'roamer'::text as roamer_role,
  -- Account defaults
  'email'::text as email_provider,
  timestamptz '2026-05-01 00:00:00+00' as account_created_at,
  -- Stable ID namespaces
  'profile:'::text as profile_prefix,
  'team:'::text as team_prefix,
  'team-member:'::text as member_prefix,
  'registration:demo-cup:'::text as cup_registration_prefix,
  'match:'::text as match_prefix,
  'match-game:'::text as game_prefix,
  'match-import:'::text as import_prefix,
  -- Shared records
  pg_temp.demo_uuid('profile:organizer') as organizer_id,
  pg_temp.demo_uuid('tournament:demo-cup') as cup_id,
  -- Stages and series
  'Group Stage'::text as group_stage,
  'Playoffs'::text as playoffs_stage,
  'group-wolves-ravens'::text as wolves_ravens,
  'group-titans-hunters'::text as titans_hunters,
  'group-wolves-titans'::text as wolves_titans,
  'semi-1'::text as semifinal_one,
  'semi-2'::text as semifinal_two,
  'final'::text as final_match,
  -- Game imports
  'finished'::text as finished_status,
  'ready'::public.dotaops_import_status as ready_status,
  interval '5 minutes' as normalization_delay,
  'dotaMatchId'::text as match_id_field,
  jsonb_build_object('demo', true, 'source', 'BE/DB-27') as source_metadata;

create temporary table demo_profile_seed (
  profile_key text primary key,
  nickname text not null,
  display_name text not null,
  role text not null,
  email text not null,
  team_key text,
  slot_order integer,
  member_role text,
  country_code char(2),
  dota_account_id bigint
) on commit drop;

insert into demo_profile_seed (
  profile_key,
  nickname,
  display_name,
  role,
  email,
  team_key,
  slot_order,
  member_role,
  country_code,
  dota_account_id
)
select entries.*
from demo_keys k
cross join lateral (values
  ('admin', 'nika_ops', 'Nika Horvat', 'admin', 'demo.admin@dotaops.local', null, null, null, 'SI', null),
  ('organizer', 'matej_novak', 'Matej Novak', k.organizer_role, 'demo.organizer@dotaops.local', null, null, null, 'SI', null),
  (k.wolves_captain, 'luka_aegis', 'Luka Kranjc', k.player_role, 'demo.player1@dotaops.local', k.wolves, 1, k.carry_role, 'SI', 900000001),
  ('player-02', 'tina_mid', 'Tina Zupan', k.player_role, 'demo.player2@dotaops.local', k.wolves, 2, 'mid', 'SI', 900000002),
  ('player-03', 'marko_anchor', 'Marko Kos', k.player_role, 'demo.player3@dotaops.local', k.wolves, 3, k.offlane_role, 'SI', 900000003),
  ('player-04', 'sara_ward', 'Sara Vidmar', k.player_role, 'demo.player4@dotaops.local', k.wolves, 4, k.support_role, 'SI', 900000004),
  ('player-05', 'nejc_smoke', 'Nejc Kolar', k.player_role, 'demo.player5@dotaops.local', k.wolves, 5, k.support_role, 'SI', 900000005),
  ('player-06', 'ivan_edge', 'Ivan Petrovic', k.player_role, 'demo.player6@dotaops.local', k.ravens, 1, k.carry_role, 'HR', 900000006),
  (k.ravens_mid, 'mia_risk', 'Mia Horvat', k.player_role, 'demo.player7@dotaops.local', k.ravens, 2, 'mid', 'HR', 900000007),
  ('player-08', 'dario_lane', 'Dario Vukovic', k.player_role, 'demo.player8@dotaops.local', k.ravens, 3, k.offlane_role, 'HR', 900000008),
  ('player-09', 'lara_rune', 'Lara Kovac', k.player_role, 'demo.player9@dotaops.local', k.ravens, 4, k.roamer_role, 'HR', 900000009),
  ('player-10', 'petra_crow', 'Petra Maric', k.player_role, 'demo.player10@dotaops.local', k.ravens, 5, k.support_role, 'HR', 900000010),
  ('player-11', 'felix_titan', 'Felix Berger', k.player_role, 'demo.player11@dotaops.local', k.titans, 1, k.carry_role, 'AT', 900000011),
  ('player-12', 'anna_tempo', 'Anna Gruber', k.player_role, 'demo.player12@dotaops.local', k.titans, 2, 'mid', 'AT', 900000012),
  ('player-13', 'leo_wall', 'Leon Weiss', k.player_role, 'demo.player13@dotaops.local', k.titans, 3, k.offlane_role, 'AT', 900000013),
  ('player-14', 'nora_roam', 'Nora Huber', k.player_role, 'demo.player14@dotaops.local', k.titans, 4, k.roamer_role, 'AT', 900000014),
  ('player-15', 'max_ward', 'Max Steiner', k.player_role, 'demo.player15@dotaops.local', k.titans, 5, k.support_role, 'AT', 900000015),
  ('player-16', 'jonas_core', 'Jonas Keller', k.player_role, 'demo.player16@dotaops.local', k.hunters, 1, k.carry_role, 'DE', 900000016),
  ('player-17', 'emil_pit', 'Emil Schneider', k.player_role, 'demo.player17@dotaops.local', k.hunters, 2, 'mid', 'DE', 900000017),
  ('player-18', 'klara_shard', 'Klara Fischer', k.player_role, 'demo.player18@dotaops.local', k.hunters, 3, k.offlane_role, 'DE', 900000018),
  ('player-19', 'paul_aegis', 'Paul Wagner', k.player_role, 'demo.player19@dotaops.local', k.hunters, 4, k.support_role, 'DE', 900000019),
  ('player-20', 'lena_guard', 'Lena Hoffmann', k.player_role, 'demo.player20@dotaops.local', k.hunters, 5, k.support_role, 'DE', 900000020),
  ('player-21', 'marco_mage', 'Marco Rossi', k.player_role, 'demo.player21@dotaops.local', k.mages, 1, k.carry_role, 'IT', 900000021),
  ('player-22', 'giulia_arcane', 'Giulia Bianchi', k.player_role, 'demo.player22@dotaops.local', k.mages, 2, 'mid', 'IT', 900000022),
  ('player-23', 'andrea_glyph', 'Andrea Romano', k.player_role, 'demo.player23@dotaops.local', k.mages, 3, k.offlane_role, 'IT', 900000023),
  ('player-24', 'sofia_scout', 'Sofia Conti', k.player_role, 'demo.player24@dotaops.local', k.mages, 4, k.roamer_role, 'IT', 900000024),
  ('player-25', 'luca_scroll', 'Luca Ferri', k.player_role, 'demo.player25@dotaops.local', k.mages, 5, k.support_role, 'IT', 900000025),
  ('player-26', 'balazs_rune', 'Balazs Nagy', k.player_role, 'demo.player26@dotaops.local', k.raiders, 1, k.carry_role, 'HU', 900000026),
  ('player-27', 'eszter_water', 'Eszter Kovacs', k.player_role, 'demo.player27@dotaops.local', k.raiders, 2, 'mid', 'HU', 900000027),
  ('player-28', 'mate_power', 'Mate Toth', k.player_role, 'demo.player28@dotaops.local', k.raiders, 3, k.offlane_role, 'HU', 900000028),
  ('player-29', 'reka_bounty', 'Reka Szabo', k.player_role, 'demo.player29@dotaops.local', k.raiders, 4, k.roamer_role, 'HU', 900000029),
  ('player-30', 'dora_lotus', 'Dora Varga', k.player_role, 'demo.player30@dotaops.local', k.raiders, 5, k.support_role, 'HU', 900000030)
) as entries;

insert into public.profiles (
  id,
  auth_user_id,
  nickname,
  display_name,
  role,
  avatar_url,
  bio,
  country_code
)
select
  pg_temp.demo_uuid(k.profile_prefix || profile_key),
  null,
  nickname,
  display_name,
  role::public.dotaops_user_role,
  'https://api.dicebear.com/9.x/initials/svg?seed=' || replace(display_name, ' ', '%20'),
  'Synthetic DotaOps player profile for local, development, and demo environments.',
  country_code
from demo_profile_seed
cross join demo_keys k
on conflict (id) do update
set nickname = excluded.nickname,
    display_name = excluded.display_name,
    role = excluded.role,
    avatar_url = excluded.avatar_url,
    bio = excluded.bio,
    country_code = excluded.country_code,
    updated_at = now();

insert into public.profile_external_accounts (
  id,
  profile_id,
  provider,
  provider_account_id,
  display_name,
  is_primary,
  verified_at,
  metadata
)
select
  pg_temp.demo_uuid('email-account:' || profile_key),
  pg_temp.demo_uuid(k.profile_prefix || profile_key),
  k.email_provider::public.dotaops_external_account_provider,
  email,
  display_name,
  true,
  k.account_created_at,
  jsonb_build_object('demo', true)
from demo_profile_seed
cross join demo_keys k
on conflict (provider, provider_account_id) do update
set profile_id = excluded.profile_id,
    display_name = excluded.display_name,
    is_primary = excluded.is_primary,
    verified_at = excluded.verified_at,
    metadata = excluded.metadata,
    updated_at = now();

-- Supabase Auth demo login accounts for local/dev/demo only.
-- Shared demo password: DotaOpsDemo123!
create temporary table demo_auth_seed on commit drop as
select
  s.profile_key,
  s.nickname,
  s.display_name,
  s.role,
  s.email,
  pg_temp.demo_uuid(k.profile_prefix || s.profile_key) as profile_id,
  coalesce(
    (
      select u.id
      from auth.users u
      where lower(u.email) = lower(s.email)
      order by u.created_at nulls last, u.id
      limit 1
    ),
    pg_temp.demo_uuid('auth-user:' || s.profile_key)
  ) as auth_user_id
from demo_profile_seed s
cross join demo_keys k
where s.role in (k.organizer_role, k.player_role);

insert into auth.users (
  instance_id,
  id,
  aud,
  role,
  email,
  encrypted_password,
  email_confirmed_at,
  confirmation_token,
  recovery_token,
  email_change_token_new,
  email_change,
  raw_app_meta_data,
  raw_user_meta_data,
  created_at,
  updated_at
)
select
  '00000000-0000-0000-0000-000000000000'::uuid,
  auth_user_id,
  'authenticated',
  'authenticated',
  email,
  crypt('DotaOpsDemo123!', gen_salt('bf')),
  k.account_created_at,
  '',
  '',
  '',
  '',
  jsonb_build_object(
    'provider', k.email_provider,
    'providers', jsonb_build_array(k.email_provider),
    'demo_seed', true
  ),
  jsonb_build_object(
    'demo', true,
    'nickname', nickname,
    'display_name', display_name,
    'account_type', role
  ),
  k.account_created_at,
  now()
from demo_auth_seed
cross join demo_keys k
on conflict (id) do update
set aud = excluded.aud,
    role = excluded.role,
    email = excluded.email,
    encrypted_password = excluded.encrypted_password,
    email_confirmed_at = excluded.email_confirmed_at,
    confirmation_token = excluded.confirmation_token,
    recovery_token = excluded.recovery_token,
    email_change_token_new = excluded.email_change_token_new,
    email_change = excluded.email_change,
    raw_app_meta_data = excluded.raw_app_meta_data,
    raw_user_meta_data = excluded.raw_user_meta_data,
    updated_at = now();

insert into auth.identities (
  id,
  user_id,
  provider_id,
  identity_data,
  provider,
  last_sign_in_at,
  created_at,
  updated_at
)
select
  pg_temp.demo_uuid('identity:' || profile_key),
  auth_user_id,
  auth_user_id::text,
  jsonb_build_object(
    'sub', auth_user_id::text,
    'email', email,
    'email_verified', true,
    'phone_verified', false
  ),
  k.email_provider,
  null,
  k.account_created_at,
  now()
from demo_auth_seed
cross join demo_keys k
on conflict (provider_id, provider) do update
set user_id = excluded.user_id,
    identity_data = excluded.identity_data,
    last_sign_in_at = excluded.last_sign_in_at,
    updated_at = now();

delete from public.profiles p
using demo_auth_seed s
where p.auth_user_id = s.auth_user_id
  and p.id <> s.profile_id
  and (
    p.nickname = s.nickname
    or p.nickname like s.nickname || '\_%' escape '\'
    or lower(p.nickname) = lower(split_part(s.email, '@', 1))
    or lower(p.nickname) like lower(split_part(s.email, '@', 1)) || '\_%' escape '\'
  );

update public.profiles p
set auth_user_id = s.auth_user_id,
    updated_at = now()
from demo_auth_seed s
where p.id = s.profile_id
  and p.auth_user_id is distinct from s.auth_user_id;

select set_config('request.dotaops.profile_id', (select organizer_id::text from demo_keys), true);

create temporary table demo_team_seed (
  team_key text primary key,
  name text not null,
  tag text not null,
  slug text not null,
  captain_key text not null,
  region text not null,
  seed_number integer,
  registration_status text,
  registration_message text
) on commit drop;

insert into demo_team_seed (
  team_key,
  name,
  tag,
  slug,
  captain_key,
  region,
  seed_number,
  registration_status,
  registration_message
)
select entries.*
from demo_keys k
cross join lateral (values
  (k.wolves, 'Ljubljana Wardens', 'LJU', 'ljubljana-wardens', k.wolves_captain, 'Slovenia', 1, k.approved, 'Roster confirmed; all five players checked in for group-stage play.'),
  (k.ravens, 'Adriatic Ravens', 'ADR', 'adriatic-ravens', 'player-06', 'Adriatic', 4, k.approved, 'Captain submitted availability and confirmed the playoff schedule.'),
  (k.titans, 'Alpine Aegis', 'ALP', 'alpine-aegis', 'player-11', 'Alps', 2, k.approved, 'Experienced roster with complete profile and match-history coverage.'),
  (k.hunters, 'Roshan Hunters Club', 'RHC', 'roshan-hunters-club', 'player-16', 'DACH', 3, k.approved, 'Objective-focused roster seeded for standings, bracket, and analytics flows.'),
  (k.mages, 'Rome Midlane', 'ROM', 'rome-midlane', 'player-21', 'Italy', null, k.pending, 'Awaiting organizer review after a late roster confirmation.'),
  (k.raiders, 'Danube Raiders', 'DNB', 'danube-raiders', 'player-26', 'Pannonia', null, k.rejected, 'Rejected because the roster missed the published check-in deadline.')
) as entries;

insert into public.teams (
  id,
  name,
  tag,
  slug,
  captain_profile_id,
  region,
  logo_url,
  banner_url,
  description,
  created_by,
  disbanded_at
)
select
  pg_temp.demo_uuid(k.team_prefix || team_key),
  name,
  tag,
  slug,
  pg_temp.demo_uuid(k.profile_prefix || captain_key),
  region,
  'https://api.dicebear.com/9.x/initials/svg?seed=' || replace(name, ' ', '%20'),
  'https://api.dicebear.com/9.x/shapes/svg?seed=' || replace(name, ' ', '%20'),
  'Synthetic regional Dota 2 roster seeded for public, team, bracket, and analytics flows.',
  null,
  null
from demo_team_seed
cross join demo_keys k
on conflict (id) do update
set name = excluded.name,
    tag = excluded.tag,
    slug = excluded.slug,
    captain_profile_id = excluded.captain_profile_id,
    region = excluded.region,
    logo_url = excluded.logo_url,
    banner_url = excluded.banner_url,
    description = excluded.description,
    disbanded_at = null,
    updated_at = now();

insert into public.team_members (
  id,
  team_id,
  profile_id,
  member_role,
  is_active,
  joined_at,
  left_at
)
select
  pg_temp.demo_uuid(k.member_prefix || profile_key),
  pg_temp.demo_uuid(k.team_prefix || team_key),
  pg_temp.demo_uuid(k.profile_prefix || profile_key),
  member_role::public.dotaops_team_member_role,
  true,
  timestamptz '2026-05-05 12:00:00+00' + ((slot_order || ' hours')::interval),
  null
from demo_profile_seed
cross join demo_keys k
where team_key is not null
on conflict (id) do update
set team_id = excluded.team_id,
    profile_id = excluded.profile_id,
    member_role = excluded.member_role,
    is_active = true,
    joined_at = excluded.joined_at,
    left_at = null,
    updated_at = now();

with hero_labels as (
  select
    'Melee'::text as melee,
    'Ranged'::text as ranged,
    'Carry'::text as carry,
    'Support'::text as support,
    'Nuker'::text as nuker,
    'Disabler'::text as disabler,
    'Escape'::text as escape,
    'Pusher'::text as pusher,
    'Initiator'::text as initiator,
    'Durable'::text as durable
)
insert into public.heroes (
  id,
  dota_hero_id,
  name,
  localized_name,
  primary_attr,
  attack_type,
  roles,
  slug,
  image_url,
  icon_url
)
select entries.*
from hero_labels h
cross join lateral (values
  (pg_temp.demo_uuid('hero:1'), 1, 'npc_dota_hero_antimage', 'Anti-Mage', 'agi', h.melee, array[h.carry, h.escape, h.nuker], 'antimage', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/antimage.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/antimage.png'),
  (pg_temp.demo_uuid('hero:2'), 2, 'npc_dota_hero_axe', 'Axe', 'str', h.melee, array[h.initiator, h.durable, h.disabler, h.carry], 'axe', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/axe.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/axe.png'),
  (pg_temp.demo_uuid('hero:3'), 3, 'npc_dota_hero_bane', 'Bane', 'all', h.ranged, array[h.support, h.disabler, h.nuker, h.durable], 'bane', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/bane.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/bane.png'),
  (pg_temp.demo_uuid('hero:4'), 4, 'npc_dota_hero_bloodseeker', 'Bloodseeker', 'agi', h.melee, array[h.carry, h.disabler, h.nuker, h.initiator], 'bloodseeker', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/bloodseeker.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/bloodseeker.png'),
  (pg_temp.demo_uuid('hero:5'), 5, 'npc_dota_hero_crystal_maiden', 'Crystal Maiden', 'int', h.ranged, array[h.support, h.disabler, h.nuker], 'crystal-maiden', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/crystal_maiden.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/crystal_maiden.png'),
  (pg_temp.demo_uuid('hero:6'), 6, 'npc_dota_hero_drow_ranger', 'Drow Ranger', 'agi', h.ranged, array[h.carry, h.disabler, h.pusher], 'drow-ranger', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/drow_ranger.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/drow_ranger.png'),
  (pg_temp.demo_uuid('hero:7'), 7, 'npc_dota_hero_earthshaker', 'Earthshaker', 'str', h.melee, array[h.support, h.initiator, h.disabler, h.nuker], 'earthshaker', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/earthshaker.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/earthshaker.png'),
  (pg_temp.demo_uuid('hero:8'), 8, 'npc_dota_hero_juggernaut', 'Juggernaut', 'agi', h.melee, array[h.carry, h.pusher, h.escape], 'juggernaut', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/juggernaut.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/juggernaut.png'),
  (pg_temp.demo_uuid('hero:9'), 9, 'npc_dota_hero_mirana', 'Mirana', 'agi', h.ranged, array[h.carry, h.support, h.escape, h.nuker, h.disabler], 'mirana', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/mirana.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/mirana.png'),
  (pg_temp.demo_uuid('hero:10'), 10, 'npc_dota_hero_morphling', 'Morphling', 'agi', h.ranged, array[h.carry, h.escape, h.durable, h.nuker, h.disabler], 'morphling', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/morphling.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/morphling.png'),
  (pg_temp.demo_uuid('hero:11'), 11, 'npc_dota_hero_nevermore', 'Shadow Fiend', 'agi', h.ranged, array[h.carry, h.nuker], 'nevermore', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/nevermore.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/nevermore.png'),
  (pg_temp.demo_uuid('hero:12'), 12, 'npc_dota_hero_phantom_lancer', 'Phantom Lancer', 'agi', h.melee, array[h.carry, h.escape, h.pusher, h.nuker], 'phantom-lancer', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/phantom_lancer.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/phantom_lancer.png'),
  (pg_temp.demo_uuid('hero:13'), 13, 'npc_dota_hero_puck', 'Puck', 'int', h.ranged, array[h.initiator, h.disabler, h.escape, h.nuker], 'puck', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/puck.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/puck.png'),
  (pg_temp.demo_uuid('hero:14'), 14, 'npc_dota_hero_pudge', 'Pudge', 'str', h.melee, array[h.disabler, h.initiator, h.durable, h.nuker], 'pudge', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/pudge.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/pudge.png'),
  (pg_temp.demo_uuid('hero:15'), 15, 'npc_dota_hero_razor', 'Razor', 'agi', h.ranged, array[h.carry, h.durable, h.nuker, h.pusher], 'razor', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/razor.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/razor.png'),
  (pg_temp.demo_uuid('hero:16'), 16, 'npc_dota_hero_sand_king', 'Sand King', 'all', h.melee, array[h.initiator, h.disabler, h.support, h.nuker, h.escape], 'sand-king', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/sand_king.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/sand_king.png'),
  (pg_temp.demo_uuid('hero:17'), 17, 'npc_dota_hero_storm_spirit', 'Storm Spirit', 'int', h.ranged, array[h.carry, h.escape, h.nuker, h.initiator, h.disabler], 'storm-spirit', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/storm_spirit.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/storm_spirit.png'),
  (pg_temp.demo_uuid('hero:18'), 18, 'npc_dota_hero_sven', 'Sven', 'str', h.melee, array[h.carry, h.disabler, h.initiator, h.durable, h.nuker], 'sven', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/sven.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/sven.png'),
  (pg_temp.demo_uuid('hero:19'), 19, 'npc_dota_hero_tiny', 'Tiny', 'str', h.melee, array[h.carry, h.nuker, h.pusher, h.initiator, h.durable, h.disabler], 'tiny', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/tiny.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/tiny.png'),
  (pg_temp.demo_uuid('hero:20'), 20, 'npc_dota_hero_vengefulspirit', 'Vengeful Spirit', 'agi', h.ranged, array[h.support, h.initiator, h.disabler, h.nuker, h.escape], 'vengefulspirit', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/vengefulspirit.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/vengefulspirit.png'),
  (pg_temp.demo_uuid('hero:21'), 21, 'npc_dota_hero_windrunner', 'Windranger', 'all', h.ranged, array[h.carry, h.support, h.disabler, h.escape, h.nuker], 'windrunner', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/windrunner.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/windrunner.png'),
  (pg_temp.demo_uuid('hero:22'), 22, 'npc_dota_hero_zuus', 'Zeus', 'int', h.ranged, array[h.nuker, h.carry], 'zuus', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/zuus.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/zuus.png'),
  (pg_temp.demo_uuid('hero:23'), 23, 'npc_dota_hero_kunkka', 'Kunkka', 'str', h.melee, array[h.carry, h.support, h.disabler, h.initiator, h.durable, h.nuker], 'kunkka', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/kunkka.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/kunkka.png'),
  (pg_temp.demo_uuid('hero:25'), 25, 'npc_dota_hero_lina', 'Lina', 'int', h.ranged, array[h.support, h.carry, h.nuker, h.disabler], 'lina', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/lina.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/lina.png'),
  (pg_temp.demo_uuid('hero:26'), 26, 'npc_dota_hero_lion', 'Lion', 'int', h.ranged, array[h.support, h.disabler, h.nuker, h.initiator], 'lion', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/lion.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/lion.png'),
  (pg_temp.demo_uuid('hero:27'), 27, 'npc_dota_hero_shadow_shaman', 'Shadow Shaman', 'int', h.ranged, array[h.support, h.pusher, h.disabler, h.nuker, h.initiator], 'shadow-shaman', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/shadow_shaman.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/shadow_shaman.png'),
  (pg_temp.demo_uuid('hero:28'), 28, 'npc_dota_hero_slardar', 'Slardar', 'str', h.melee, array[h.carry, h.durable, h.initiator, h.disabler, h.escape], 'slardar', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/slardar.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/slardar.png'),
  (pg_temp.demo_uuid('hero:29'), 29, 'npc_dota_hero_tidehunter', 'Tidehunter', 'str', h.melee, array[h.initiator, h.durable, h.disabler, h.nuker, h.carry], 'tidehunter', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/tidehunter.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/tidehunter.png'),
  (pg_temp.demo_uuid('hero:30'), 30, 'npc_dota_hero_witch_doctor', 'Witch Doctor', 'int', h.ranged, array[h.support, h.nuker, h.disabler], 'witch-doctor', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/witch_doctor.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/witch_doctor.png'),
  (pg_temp.demo_uuid('hero:31'), 31, 'npc_dota_hero_lich', 'Lich', 'int', h.ranged, array[h.support, h.nuker], 'lich', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/lich.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/lich.png'),
  (pg_temp.demo_uuid('hero:32'), 32, 'npc_dota_hero_riki', 'Riki', 'agi', h.melee, array[h.carry, h.escape, h.disabler], 'riki', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/riki.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/riki.png'),
  (pg_temp.demo_uuid('hero:33'), 33, 'npc_dota_hero_enigma', 'Enigma', 'all', h.ranged, array[h.disabler, h.initiator, h.pusher], 'enigma', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/enigma.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/enigma.png'),
  (pg_temp.demo_uuid('hero:34'), 34, 'npc_dota_hero_tinker', 'Tinker', 'int', h.ranged, array[h.carry, h.nuker, h.pusher], 'tinker', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/tinker.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/tinker.png'),
  (pg_temp.demo_uuid('hero:35'), 35, 'npc_dota_hero_sniper', 'Sniper', 'agi', h.ranged, array[h.carry, h.nuker], 'sniper', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/sniper.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/sniper.png'),
  (pg_temp.demo_uuid('hero:36'), 36, 'npc_dota_hero_necrolyte', 'Necrophos', 'int', h.ranged, array[h.carry, h.nuker, h.durable, h.disabler], 'necrolyte', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/necrolyte.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/necrolyte.png'),
  (pg_temp.demo_uuid('hero:37'), 37, 'npc_dota_hero_warlock', 'Warlock', 'int', h.ranged, array[h.support, h.initiator, h.disabler], 'warlock', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/warlock.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/warlock.png'),
  (pg_temp.demo_uuid('hero:38'), 38, 'npc_dota_hero_beastmaster', 'Beastmaster', 'all', h.melee, array[h.initiator, h.disabler, h.durable, h.nuker], 'beastmaster', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/beastmaster.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/beastmaster.png'),
  (pg_temp.demo_uuid('hero:39'), 39, 'npc_dota_hero_queenofpain', 'Queen of Pain', 'int', h.ranged, array[h.carry, h.nuker, h.escape], 'queenofpain', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/queenofpain.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/queenofpain.png'),
  (pg_temp.demo_uuid('hero:40'), 40, 'npc_dota_hero_venomancer', 'Venomancer', 'all', h.ranged, array[h.support, h.nuker, h.initiator, h.pusher, h.disabler], 'venomancer', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/venomancer.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/venomancer.png'),
  (pg_temp.demo_uuid('hero:41'), 41, 'npc_dota_hero_faceless_void', 'Faceless Void', 'agi', h.melee, array[h.carry, h.initiator, h.disabler, h.escape, h.durable], 'faceless-void', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/faceless_void.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/faceless_void.png'),
  (pg_temp.demo_uuid('hero:42'), 42, 'npc_dota_hero_skeleton_king', 'Wraith King', 'str', h.melee, array[h.carry, h.support, h.durable, h.disabler, h.initiator], 'skeleton-king', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/skeleton_king.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/skeleton_king.png'),
  (pg_temp.demo_uuid('hero:43'), 43, 'npc_dota_hero_death_prophet', 'Death Prophet', 'all', h.ranged, array[h.carry, h.pusher, h.nuker, h.disabler], 'death-prophet', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/death_prophet.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/death_prophet.png'),
  (pg_temp.demo_uuid('hero:44'), 44, 'npc_dota_hero_phantom_assassin', 'Phantom Assassin', 'agi', h.melee, array[h.carry, h.escape], 'phantom-assassin', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/phantom_assassin.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/phantom_assassin.png'),
  (pg_temp.demo_uuid('hero:45'), 45, 'npc_dota_hero_pugna', 'Pugna', 'int', h.ranged, array[h.nuker, h.pusher], 'pugna', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/pugna.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/pugna.png'),
  (pg_temp.demo_uuid('hero:46'), 46, 'npc_dota_hero_templar_assassin', 'Templar Assassin', 'agi', h.ranged, array[h.carry, h.escape], 'templar-assassin', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/templar_assassin.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/templar_assassin.png'),
  (pg_temp.demo_uuid('hero:47'), 47, 'npc_dota_hero_viper', 'Viper', 'agi', h.ranged, array[h.carry, h.durable, h.initiator, h.disabler], 'viper', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/viper.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/viper.png'),
  (pg_temp.demo_uuid('hero:48'), 48, 'npc_dota_hero_luna', 'Luna', 'agi', h.ranged, array[h.carry, h.nuker, h.pusher], 'luna', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/luna.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/luna.png'),
  (pg_temp.demo_uuid('hero:49'), 49, 'npc_dota_hero_dragon_knight', 'Dragon Knight', 'str', h.melee, array[h.carry, h.pusher, h.durable, h.disabler, h.initiator, h.nuker], 'dragon-knight', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/dragon_knight.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/dragon_knight.png'),
  (pg_temp.demo_uuid('hero:50'), 50, 'npc_dota_hero_dazzle', 'Dazzle', 'all', h.ranged, array[h.support, h.nuker, h.disabler], 'dazzle', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/dazzle.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/dazzle.png'),
  (pg_temp.demo_uuid('hero:51'), 51, 'npc_dota_hero_rattletrap', 'Clockwerk', 'str', h.melee, array[h.initiator, h.disabler, h.durable, h.nuker], 'rattletrap', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/rattletrap.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/rattletrap.png'),
  (pg_temp.demo_uuid('hero:52'), 52, 'npc_dota_hero_leshrac', 'Leshrac', 'int', h.ranged, array[h.carry, h.support, h.nuker, h.pusher, h.disabler], 'leshrac', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/leshrac.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/leshrac.png'),
  (pg_temp.demo_uuid('hero:53'), 53, 'npc_dota_hero_furion', 'Nature''s Prophet', 'all', h.ranged, array[h.carry, h.pusher, h.escape, h.nuker], 'furion', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/furion.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/furion.png'),
  (pg_temp.demo_uuid('hero:54'), 54, 'npc_dota_hero_life_stealer', 'Lifestealer', 'str', h.melee, array[h.carry, h.durable, h.escape, h.disabler], 'life-stealer', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/life_stealer.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/life_stealer.png'),
  (pg_temp.demo_uuid('hero:55'), 55, 'npc_dota_hero_dark_seer', 'Dark Seer', 'int', h.melee, array[h.initiator, h.escape, h.disabler], 'dark-seer', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/dark_seer.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/dark_seer.png'),
  (pg_temp.demo_uuid('hero:56'), 56, 'npc_dota_hero_clinkz', 'Clinkz', 'agi', h.ranged, array[h.carry, h.escape, h.pusher], 'clinkz', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/clinkz.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/clinkz.png'),
  (pg_temp.demo_uuid('hero:57'), 57, 'npc_dota_hero_omniknight', 'Omniknight', 'str', h.melee, array[h.support, h.durable, h.nuker], 'omniknight', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/omniknight.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/omniknight.png'),
  (pg_temp.demo_uuid('hero:58'), 58, 'npc_dota_hero_enchantress', 'Enchantress', 'int', h.ranged, array[h.support, h.pusher, h.durable, h.disabler], 'enchantress', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/enchantress.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/enchantress.png'),
  (pg_temp.demo_uuid('hero:59'), 59, 'npc_dota_hero_huskar', 'Huskar', 'str', h.ranged, array[h.carry, h.durable, h.initiator], 'huskar', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/huskar.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/huskar.png'),
  (pg_temp.demo_uuid('hero:60'), 60, 'npc_dota_hero_night_stalker', 'Night Stalker', 'str', h.melee, array[h.carry, h.initiator, h.durable, h.disabler, h.nuker], 'night-stalker', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/night_stalker.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/night_stalker.png'),
  (pg_temp.demo_uuid('hero:61'), 61, 'npc_dota_hero_broodmother', 'Broodmother', 'agi', h.melee, array[h.carry, h.pusher, h.escape, h.nuker], 'broodmother', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/broodmother.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/broodmother.png'),
  (pg_temp.demo_uuid('hero:62'), 62, 'npc_dota_hero_bounty_hunter', 'Bounty Hunter', 'agi', h.melee, array[h.escape, h.nuker], 'bounty-hunter', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/bounty_hunter.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/bounty_hunter.png'),
  (pg_temp.demo_uuid('hero:63'), 63, 'npc_dota_hero_weaver', 'Weaver', 'agi', h.ranged, array[h.carry, h.escape], 'weaver', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/weaver.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/weaver.png'),
  (pg_temp.demo_uuid('hero:64'), 64, 'npc_dota_hero_jakiro', 'Jakiro', 'int', h.ranged, array[h.support, h.nuker, h.pusher, h.disabler], 'jakiro', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/jakiro.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/jakiro.png'),
  (pg_temp.demo_uuid('hero:65'), 65, 'npc_dota_hero_batrider', 'Batrider', 'all', h.ranged, array[h.initiator, h.disabler, h.escape], 'batrider', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/batrider.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/batrider.png'),
  (pg_temp.demo_uuid('hero:66'), 66, 'npc_dota_hero_chen', 'Chen', 'int', h.ranged, array[h.support, h.pusher], 'chen', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/chen.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/chen.png'),
  (pg_temp.demo_uuid('hero:67'), 67, 'npc_dota_hero_spectre', 'Spectre', 'agi', h.melee, array[h.carry, h.durable, h.escape], 'spectre', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/spectre.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/spectre.png'),
  (pg_temp.demo_uuid('hero:68'), 68, 'npc_dota_hero_ancient_apparition', 'Ancient Apparition', 'int', h.ranged, array[h.support, h.disabler, h.nuker], 'ancient-apparition', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/ancient_apparition.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/ancient_apparition.png'),
  (pg_temp.demo_uuid('hero:69'), 69, 'npc_dota_hero_doom_bringer', 'Doom', 'str', h.melee, array[h.carry, h.disabler, h.initiator, h.durable, h.nuker], 'doom-bringer', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/doom_bringer.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/doom_bringer.png'),
  (pg_temp.demo_uuid('hero:70'), 70, 'npc_dota_hero_ursa', 'Ursa', 'agi', h.melee, array[h.carry, h.durable, h.disabler], 'ursa', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/ursa.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/ursa.png'),
  (pg_temp.demo_uuid('hero:71'), 71, 'npc_dota_hero_spirit_breaker', 'Spirit Breaker', 'str', h.melee, array[h.carry, h.initiator, h.disabler, h.durable, h.escape], 'spirit-breaker', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/spirit_breaker.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/spirit_breaker.png'),
  (pg_temp.demo_uuid('hero:72'), 72, 'npc_dota_hero_gyrocopter', 'Gyrocopter', 'agi', h.ranged, array[h.carry, h.nuker, h.disabler], 'gyrocopter', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/gyrocopter.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/gyrocopter.png'),
  (pg_temp.demo_uuid('hero:73'), 73, 'npc_dota_hero_alchemist', 'Alchemist', 'str', h.melee, array[h.carry, h.support, h.durable, h.disabler, h.initiator, h.nuker], 'alchemist', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/alchemist.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/alchemist.png'),
  (pg_temp.demo_uuid('hero:74'), 74, 'npc_dota_hero_invoker', 'Invoker', 'int', h.ranged, array[h.carry, h.nuker, h.disabler, h.escape, h.pusher], 'invoker', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/invoker.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/invoker.png'),
  (pg_temp.demo_uuid('hero:75'), 75, 'npc_dota_hero_silencer', 'Silencer', 'int', h.ranged, array[h.carry, h.support, h.disabler, h.initiator, h.nuker], 'silencer', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/silencer.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/silencer.png'),
  (pg_temp.demo_uuid('hero:76'), 76, 'npc_dota_hero_obsidian_destroyer', 'Outworld Destroyer', 'int', h.ranged, array[h.carry, h.nuker, h.disabler], 'obsidian-destroyer', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/obsidian_destroyer.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/obsidian_destroyer.png'),
  (pg_temp.demo_uuid('hero:77'), 77, 'npc_dota_hero_lycan', 'Lycan', 'str', h.melee, array[h.carry, h.pusher, h.durable, h.escape], 'lycan', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/lycan.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/lycan.png'),
  (pg_temp.demo_uuid('hero:78'), 78, 'npc_dota_hero_brewmaster', 'Brewmaster', 'all', h.melee, array[h.carry, h.initiator, h.durable, h.disabler, h.nuker], 'brewmaster', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/brewmaster.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/brewmaster.png'),
  (pg_temp.demo_uuid('hero:79'), 79, 'npc_dota_hero_shadow_demon', 'Shadow Demon', 'int', h.ranged, array[h.support, h.disabler, h.initiator, h.nuker], 'shadow-demon', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/shadow_demon.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/shadow_demon.png'),
  (pg_temp.demo_uuid('hero:80'), 80, 'npc_dota_hero_lone_druid', 'Lone Druid', 'agi', h.ranged, array[h.carry, h.pusher, h.durable], 'lone-druid', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/lone_druid.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/lone_druid.png'),
  (pg_temp.demo_uuid('hero:81'), 81, 'npc_dota_hero_chaos_knight', 'Chaos Knight', 'str', h.melee, array[h.carry, h.disabler, h.durable, h.pusher, h.initiator], 'chaos-knight', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/chaos_knight.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/chaos_knight.png'),
  (pg_temp.demo_uuid('hero:82'), 82, 'npc_dota_hero_meepo', 'Meepo', 'agi', h.melee, array[h.carry, h.escape, h.nuker, h.disabler, h.initiator, h.pusher], 'meepo', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/meepo.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/meepo.png'),
  (pg_temp.demo_uuid('hero:83'), 83, 'npc_dota_hero_treant', 'Treant Protector', 'str', h.melee, array[h.support, h.initiator, h.durable, h.disabler, h.escape], 'treant', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/treant.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/treant.png'),
  (pg_temp.demo_uuid('hero:84'), 84, 'npc_dota_hero_ogre_magi', 'Ogre Magi', 'str', h.melee, array[h.support, h.nuker, h.disabler, h.durable, h.initiator], 'ogre-magi', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/ogre_magi.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/ogre_magi.png'),
  (pg_temp.demo_uuid('hero:85'), 85, 'npc_dota_hero_undying', 'Undying', 'str', h.melee, array[h.support, h.durable, h.disabler, h.nuker], 'undying', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/undying.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/undying.png'),
  (pg_temp.demo_uuid('hero:86'), 86, 'npc_dota_hero_rubick', 'Rubick', 'int', h.ranged, array[h.support, h.disabler, h.nuker], 'rubick', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/rubick.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/rubick.png'),
  (pg_temp.demo_uuid('hero:87'), 87, 'npc_dota_hero_disruptor', 'Disruptor', 'int', h.ranged, array[h.support, h.disabler, h.nuker, h.initiator], 'disruptor', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/disruptor.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/disruptor.png'),
  (pg_temp.demo_uuid('hero:88'), 88, 'npc_dota_hero_nyx_assassin', 'Nyx Assassin', 'all', h.melee, array[h.disabler, h.nuker, h.initiator, h.escape], 'nyx-assassin', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/nyx_assassin.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/nyx_assassin.png'),
  (pg_temp.demo_uuid('hero:89'), 89, 'npc_dota_hero_naga_siren', 'Naga Siren', 'agi', h.melee, array[h.carry, h.support, h.pusher, h.disabler, h.initiator, h.escape], 'naga-siren', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/naga_siren.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/naga_siren.png'),
  (pg_temp.demo_uuid('hero:90'), 90, 'npc_dota_hero_keeper_of_the_light', 'Keeper of the Light', 'int', h.ranged, array[h.support, h.nuker, h.disabler], 'keeper-of-the-light', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/keeper_of_the_light.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/keeper_of_the_light.png'),
  (pg_temp.demo_uuid('hero:91'), 91, 'npc_dota_hero_wisp', 'Io', 'all', h.ranged, array[h.support, h.escape, h.nuker], 'wisp', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/wisp.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/wisp.png'),
  (pg_temp.demo_uuid('hero:92'), 92, 'npc_dota_hero_visage', 'Visage', 'all', h.ranged, array[h.support, h.nuker, h.durable, h.disabler, h.pusher], 'visage', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/visage.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/visage.png'),
  (pg_temp.demo_uuid('hero:93'), 93, 'npc_dota_hero_slark', 'Slark', 'agi', h.melee, array[h.carry, h.escape, h.disabler, h.nuker], 'slark', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/slark.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/slark.png'),
  (pg_temp.demo_uuid('hero:94'), 94, 'npc_dota_hero_medusa', 'Medusa', 'agi', h.ranged, array[h.carry, h.disabler, h.durable], 'medusa', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/medusa.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/medusa.png'),
  (pg_temp.demo_uuid('hero:95'), 95, 'npc_dota_hero_troll_warlord', 'Troll Warlord', 'agi', h.ranged, array[h.carry, h.pusher, h.disabler, h.durable], 'troll-warlord', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/troll_warlord.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/troll_warlord.png'),
  (pg_temp.demo_uuid('hero:96'), 96, 'npc_dota_hero_centaur', 'Centaur Warrunner', 'str', h.melee, array[h.durable, h.initiator, h.disabler, h.nuker, h.escape], 'centaur', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/centaur.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/centaur.png'),
  (pg_temp.demo_uuid('hero:97'), 97, 'npc_dota_hero_magnataur', 'Magnus', 'all', h.melee, array[h.initiator, h.disabler, h.nuker, h.escape], 'magnataur', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/magnataur.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/magnataur.png'),
  (pg_temp.demo_uuid('hero:98'), 98, 'npc_dota_hero_shredder', 'Timbersaw', 'str', h.melee, array[h.nuker, h.durable, h.escape], 'shredder', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/shredder.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/shredder.png'),
  (pg_temp.demo_uuid('hero:99'), 99, 'npc_dota_hero_bristleback', 'Bristleback', 'str', h.melee, array[h.carry, h.durable, h.initiator, h.nuker], 'bristleback', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/bristleback.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/bristleback.png'),
  (pg_temp.demo_uuid('hero:100'), 100, 'npc_dota_hero_tusk', 'Tusk', 'str', h.melee, array[h.initiator, h.disabler, h.nuker], 'tusk', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/tusk.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/tusk.png'),
  (pg_temp.demo_uuid('hero:101'), 101, 'npc_dota_hero_skywrath_mage', 'Skywrath Mage', 'int', h.ranged, array[h.support, h.nuker, h.disabler], 'skywrath-mage', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/skywrath_mage.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/skywrath_mage.png'),
  (pg_temp.demo_uuid('hero:102'), 102, 'npc_dota_hero_abaddon', 'Abaddon', 'all', h.melee, array[h.support, h.carry, h.durable], 'abaddon', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/abaddon.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/abaddon.png'),
  (pg_temp.demo_uuid('hero:103'), 103, 'npc_dota_hero_elder_titan', 'Elder Titan', 'str', h.melee, array[h.initiator, h.disabler, h.nuker, h.durable], 'elder-titan', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/elder_titan.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/elder_titan.png'),
  (pg_temp.demo_uuid('hero:104'), 104, 'npc_dota_hero_legion_commander', 'Legion Commander', 'str', h.melee, array[h.carry, h.disabler, h.initiator, h.durable, h.nuker], 'legion-commander', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/legion_commander.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/legion_commander.png'),
  (pg_temp.demo_uuid('hero:105'), 105, 'npc_dota_hero_techies', 'Techies', 'all', h.ranged, array[h.nuker, h.disabler], 'techies', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/techies.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/techies.png'),
  (pg_temp.demo_uuid('hero:106'), 106, 'npc_dota_hero_ember_spirit', 'Ember Spirit', 'agi', h.melee, array[h.carry, h.escape, h.nuker, h.disabler, h.initiator], 'ember-spirit', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/ember_spirit.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/ember_spirit.png'),
  (pg_temp.demo_uuid('hero:107'), 107, 'npc_dota_hero_earth_spirit', 'Earth Spirit', 'str', h.melee, array[h.nuker, h.escape, h.disabler, h.initiator, h.durable], 'earth-spirit', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/earth_spirit.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/earth_spirit.png'),
  (pg_temp.demo_uuid('hero:108'), 108, 'npc_dota_hero_abyssal_underlord', 'Underlord', 'str', h.melee, array[h.support, h.nuker, h.disabler, h.durable, h.escape], 'abyssal-underlord', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/abyssal_underlord.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/abyssal_underlord.png'),
  (pg_temp.demo_uuid('hero:109'), 109, 'npc_dota_hero_terrorblade', 'Terrorblade', 'agi', h.melee, array[h.carry, h.pusher, h.nuker], 'terrorblade', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/terrorblade.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/terrorblade.png'),
  (pg_temp.demo_uuid('hero:110'), 110, 'npc_dota_hero_phoenix', 'Phoenix', 'str', h.ranged, array[h.support, h.nuker, h.initiator, h.escape, h.disabler], 'phoenix', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/phoenix.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/phoenix.png'),
  (pg_temp.demo_uuid('hero:111'), 111, 'npc_dota_hero_oracle', 'Oracle', 'int', h.ranged, array[h.support, h.nuker, h.disabler, h.escape], 'oracle', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/oracle.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/oracle.png'),
  (pg_temp.demo_uuid('hero:112'), 112, 'npc_dota_hero_winter_wyvern', 'Winter Wyvern', 'int', h.ranged, array[h.support, h.disabler, h.nuker], 'winter-wyvern', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/winter_wyvern.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/winter_wyvern.png'),
  (pg_temp.demo_uuid('hero:113'), 113, 'npc_dota_hero_arc_warden', 'Arc Warden', 'all', h.ranged, array[h.carry, h.escape, h.nuker], 'arc-warden', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/arc_warden.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/arc_warden.png'),
  (pg_temp.demo_uuid('hero:114'), 114, 'npc_dota_hero_monkey_king', 'Monkey King', 'agi', h.melee, array[h.carry, h.escape, h.disabler, h.initiator], 'monkey-king', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/monkey_king.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/monkey_king.png'),
  (pg_temp.demo_uuid('hero:119'), 119, 'npc_dota_hero_dark_willow', 'Dark Willow', 'int', h.ranged, array[h.support, h.nuker, h.disabler, h.escape], 'dark-willow', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/dark_willow.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/dark_willow.png'),
  (pg_temp.demo_uuid('hero:120'), 120, 'npc_dota_hero_pangolier', 'Pangolier', 'all', h.melee, array[h.carry, h.nuker, h.disabler, h.durable, h.escape, h.initiator], 'pangolier', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/pangolier.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/pangolier.png'),
  (pg_temp.demo_uuid('hero:121'), 121, 'npc_dota_hero_grimstroke', 'Grimstroke', 'int', h.ranged, array[h.support, h.nuker, h.disabler, h.escape], 'grimstroke', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/grimstroke.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/grimstroke.png'),
  (pg_temp.demo_uuid('hero:123'), 123, 'npc_dota_hero_hoodwink', 'Hoodwink', 'agi', h.ranged, array[h.support, h.nuker, h.escape, h.disabler], 'hoodwink', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/hoodwink.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/hoodwink.png'),
  (pg_temp.demo_uuid('hero:126'), 126, 'npc_dota_hero_void_spirit', 'Void Spirit', 'all', h.melee, array[h.carry, h.escape, h.nuker, h.disabler], 'void-spirit', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/void_spirit.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/void_spirit.png'),
  (pg_temp.demo_uuid('hero:128'), 128, 'npc_dota_hero_snapfire', 'Snapfire', 'all', h.ranged, array[h.support, h.nuker, h.disabler, h.escape], 'snapfire', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/snapfire.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/snapfire.png'),
  (pg_temp.demo_uuid('hero:129'), 129, 'npc_dota_hero_mars', 'Mars', 'str', h.melee, array[h.carry, h.initiator, h.disabler, h.durable], 'mars', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/mars.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/mars.png'),
  (pg_temp.demo_uuid('hero:131'), 131, 'npc_dota_hero_ringmaster', 'Ringmaster', 'int', h.ranged, array[h.support, h.nuker, h.escape, h.disabler], 'ringmaster', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/ringmaster.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/ringmaster.png'),
  (pg_temp.demo_uuid('hero:135'), 135, 'npc_dota_hero_dawnbreaker', 'Dawnbreaker', 'str', h.melee, array[h.carry, h.durable], 'dawnbreaker', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/dawnbreaker.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/dawnbreaker.png'),
  (pg_temp.demo_uuid('hero:136'), 136, 'npc_dota_hero_marci', 'Marci', 'all', h.melee, array[h.support, h.carry, h.initiator, h.disabler, h.escape], 'marci', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/marci.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/marci.png'),
  (pg_temp.demo_uuid('hero:137'), 137, 'npc_dota_hero_primal_beast', 'Primal Beast', 'str', h.melee, array[h.initiator, h.durable, h.disabler], 'primal-beast', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/primal_beast.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/primal_beast.png'),
  (pg_temp.demo_uuid('hero:138'), 138, 'npc_dota_hero_muerta', 'Muerta', 'int', h.ranged, array[h.carry, h.nuker, h.disabler], 'muerta', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/muerta.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/muerta.png'),
  (pg_temp.demo_uuid('hero:145'), 145, 'npc_dota_hero_kez', 'Kez', 'agi', h.melee, array[h.carry, h.escape, h.disabler], 'kez', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/kez.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/kez.png'),
  (pg_temp.demo_uuid('hero:155'), 155, 'npc_dota_hero_largo', 'Largo', 'str', h.melee, array[h.durable, h.disabler, h.support], 'largo', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/largo.png', 'https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/largo.png')
) as entries
on conflict (dota_hero_id) do update
set name = excluded.name,
    localized_name = excluded.localized_name,
    primary_attr = excluded.primary_attr,
    attack_type = excluded.attack_type,
    roles = excluded.roles,
    slug = excluded.slug,
    image_url = excluded.image_url,
    icon_url = excluded.icon_url,
    updated_at = now();

create temporary table demo_tournament_seed (
  tournament_key text primary key,
  slug text not null,
  title text not null,
  status text not null,
  format text not null,
  starts_at timestamptz not null,
  ends_at timestamptz,
  registration_opens_at timestamptz,
  registration_closes_at timestamptz,
  published_at timestamptz,
  is_public boolean not null,
  max_teams integer not null,
  description text,
  rules text,
  prize_pool text,
  settings jsonb not null
) on commit drop;

insert into demo_tournament_seed (
  tournament_key,
  slug,
  title,
  status,
  format,
  starts_at,
  ends_at,
  registration_opens_at,
  registration_closes_at,
  published_at,
  is_public,
  max_teams,
  description,
  rules,
  prize_pool,
  settings
)
values
  (
    'demo-cup',
    'ljubljana-summer-circuit-2026',
    'Ljubljana Summer Circuit 2026',
    'live',
    'groups_playoff',
    timestamptz '2026-06-01 12:00:00+00',
    timestamptz '2026-06-07 20:00:00+00',
    timestamptz '2026-05-01 08:00:00+00',
    timestamptz '2026-05-25 20:00:00+00',
    timestamptz '2026-05-26 10:00:00+00',
    true,
    8,
    'Regional Dota 2 weekend circuit with registration review, group play, playoff bracket, imported games and analytics.',
    'Best-of-three group stage and semifinals. Grand final is best-of-five. Synthetic data only.',
    '2500 EUR community prize pool',
    '{"teamSize":5,"minTeams":4,"maxTeams":8,"bestOf":3,"format":"groups_playoff","allowSubstitutes":true,"checkInEnabled":true}'::jsonb
  ),
  (
    'open-qualifier',
    'adriatic-open-qualifier-2026',
    'Adriatic Open Qualifier 2026',
    'registration',
    'single_elimination',
    timestamptz '2026-06-15 14:00:00+00',
    timestamptz '2026-06-16 20:00:00+00',
    timestamptz '2026-06-03 08:00:00+00',
    timestamptz '2026-06-12 20:00:00+00',
    timestamptz '2026-06-03 09:00:00+00',
    true,
    8,
    'Registration-open qualifier for teams across Slovenia, Croatia, Italy, Austria, Germany and Hungary.',
    'Single-elimination qualifier with roster checks before the first round. Synthetic data only.',
    'Top seed into Ljubljana Summer Circuit',
    '{"teamSize":5,"minTeams":2,"maxTeams":8,"bestOf":3,"format":"single_elimination","allowSubstitutes":true,"checkInEnabled":false}'::jsonb
  );

insert into public.tournaments (
  id,
  slug,
  title,
  status,
  format,
  organizer_profile_id,
  description,
  rules,
  prize_pool,
  max_teams,
  starts_at,
  ends_at,
  registration_opens_at,
  registration_closes_at,
  is_public,
  created_by,
  timezone,
  check_in_opens_at,
  check_in_closes_at,
  published_at,
  settings
)
select
  pg_temp.demo_uuid('tournament:' || tournament_key),
  slug,
  title,
  status::public.dotaops_tournament_status,
  format::public.dotaops_tournament_format,
  k.organizer_id,
  description,
  rules,
  prize_pool,
  max_teams,
  starts_at,
  ends_at,
  registration_opens_at,
  registration_closes_at,
  is_public,
  null,
  'Europe/Ljubljana',
  starts_at - interval '2 hours',
  starts_at - interval '30 minutes',
  published_at,
  settings
from demo_tournament_seed
cross join demo_keys k
on conflict (id) do update
set slug = excluded.slug,
    title = excluded.title,
    status = excluded.status,
    format = excluded.format,
    organizer_profile_id = excluded.organizer_profile_id,
    description = excluded.description,
    rules = excluded.rules,
    prize_pool = excluded.prize_pool,
    max_teams = excluded.max_teams,
    starts_at = excluded.starts_at,
    ends_at = excluded.ends_at,
    registration_opens_at = excluded.registration_opens_at,
    registration_closes_at = excluded.registration_closes_at,
    is_public = excluded.is_public,
    timezone = excluded.timezone,
    check_in_opens_at = excluded.check_in_opens_at,
    check_in_closes_at = excluded.check_in_closes_at,
    published_at = excluded.published_at,
    settings = excluded.settings,
    updated_at = now();

insert into public.tournament_staff (
  id,
  tournament_id,
  profile_id,
  staff_role
)
select
  pg_temp.demo_uuid('tournament-staff:' || tournament_key || ':organizer'),
  pg_temp.demo_uuid('tournament:' || tournament_key),
  k.organizer_id,
  'owner'::public.dotaops_tournament_staff_role
from demo_tournament_seed
cross join demo_keys k
on conflict (tournament_id, profile_id) do update
set staff_role = excluded.staff_role,
    updated_at = now();

insert into public.tournament_registrations (
  id,
  tournament_id,
  team_id,
  captain_profile_id,
  status,
  message,
  reviewed_by,
  reviewed_at,
  seed_number,
  checked_in_at,
  contact_email,
  metadata
)
select
  pg_temp.demo_uuid(k.cup_registration_prefix || team_key),
  k.cup_id,
  pg_temp.demo_uuid(k.team_prefix || team_key),
  pg_temp.demo_uuid(k.profile_prefix || captain_key),
  registration_status::public.dotaops_registration_status,
  registration_message,
  case when registration_status in (k.approved, k.rejected, 'waitlisted') then k.organizer_id else null end,
  case when registration_status in (k.approved, k.rejected, 'waitlisted') then timestamptz '2026-05-26 11:00:00+00' else null end,
  seed_number,
  case when registration_status = k.approved then timestamptz '2026-06-01 10:45:00+00' else null end,
  replace(team_key, '-', '.') || '@dotaops.local',
  k.source_metadata
from demo_team_seed
cross join demo_keys k
on conflict (tournament_id, team_id) do update
set captain_profile_id = excluded.captain_profile_id,
    status = excluded.status,
    message = excluded.message,
    reviewed_by = excluded.reviewed_by,
    reviewed_at = excluded.reviewed_at,
    seed_number = excluded.seed_number,
    checked_in_at = excluded.checked_in_at,
    contact_email = excluded.contact_email,
    metadata = excluded.metadata,
    updated_at = now();

insert into public.tournament_registrations (
  id,
  tournament_id,
  team_id,
  captain_profile_id,
  status,
  message,
  contact_email,
  metadata
)
select
  pg_temp.demo_uuid('registration:open-qualifier:rune-raiders'),
  pg_temp.demo_uuid('tournament:open-qualifier'),
  pg_temp.demo_uuid('team:rune-raiders'),
  pg_temp.demo_uuid('profile:player-26'),
  k.pending::public.dotaops_registration_status,
  'Pending qualifier entry awaiting organizer review.',
  'rune.raiders@dotaops.local',
  k.source_metadata
from demo_keys k
on conflict (tournament_id, team_id) do update
set captain_profile_id = excluded.captain_profile_id,
    status = excluded.status,
    message = excluded.message,
    contact_email = excluded.contact_email,
    metadata = excluded.metadata,
    reviewed_by = null,
    reviewed_at = null,
    seed_number = null,
    checked_in_at = null,
    updated_at = now();

insert into public.tournament_registration_members (
  id,
  registration_id,
  profile_id,
  team_member_id,
  member_role,
  is_starter
)
select
  pg_temp.demo_uuid('registration-member:demo-cup:' || p.profile_key),
  pg_temp.demo_uuid(k.cup_registration_prefix || p.team_key),
  pg_temp.demo_uuid(k.profile_prefix || p.profile_key),
  pg_temp.demo_uuid(k.member_prefix || p.profile_key),
  p.member_role::public.dotaops_team_member_role,
  true
from demo_profile_seed p
cross join demo_keys k
where p.team_key is not null
on conflict (id) do update
set registration_id = excluded.registration_id,
    profile_id = excluded.profile_id,
    team_member_id = excluded.team_member_id,
    member_role = excluded.member_role,
    is_starter = true,
    manual_player_id = null,
    manual_display_name = null,
    manual_nickname = null,
    manual_note = null,
    updated_at = now();

insert into public.tournament_registration_members (
  id,
  registration_id,
  profile_id,
  team_member_id,
  member_role,
  is_starter
)
select
  pg_temp.demo_uuid('registration-member:open-qualifier:' || p.profile_key),
  pg_temp.demo_uuid('registration:open-qualifier:rune-raiders'),
  pg_temp.demo_uuid(k.profile_prefix || p.profile_key),
  pg_temp.demo_uuid(k.member_prefix || p.profile_key),
  p.member_role::public.dotaops_team_member_role,
  true
from demo_profile_seed p
cross join demo_keys k
where p.team_key = k.raiders
on conflict (id) do update
set registration_id = excluded.registration_id,
    profile_id = excluded.profile_id,
    team_member_id = excluded.team_member_id,
    member_role = excluded.member_role,
    is_starter = true,
    manual_player_id = null,
    manual_display_name = null,
    manual_nickname = null,
    manual_note = null,
    updated_at = now();

insert into public.tournament_groups (
  id,
  tournament_id,
  name,
  sort_order,
  settings
)
values
  (
    pg_temp.demo_uuid('group:demo-cup:a'),
    (select cup_id from demo_keys),
    'Group A',
    1,
    '{"demo":true}'::jsonb
  )
on conflict (id) do update
set sort_order = excluded.sort_order,
    name = excluded.name,
    settings = excluded.settings,
    updated_at = now();

insert into public.tournament_group_teams (
  id,
  group_id,
  team_id,
  registration_id,
  seed_number
)
select
  pg_temp.demo_uuid('group-team:demo-cup:a:' || team_key),
  pg_temp.demo_uuid('group:demo-cup:a'),
  pg_temp.demo_uuid(k.team_prefix || team_key),
  pg_temp.demo_uuid(k.cup_registration_prefix || team_key),
  seed_number
from demo_team_seed
cross join demo_keys k
where registration_status = k.approved
on conflict (group_id, team_id) do update
set registration_id = excluded.registration_id,
    seed_number = excluded.seed_number,
    updated_at = now();

create temporary table demo_match_seed (
  match_key text primary key,
  stage_name text not null,
  group_key text,
  round_name text not null,
  round_number integer not null,
  bracket_position integer,
  status text not null,
  scheduled_at timestamptz,
  started_at timestamptz,
  finished_at timestamptz,
  best_of integer not null,
  team_a_key text,
  team_b_key text,
  score_a integer not null,
  score_b integer not null,
  winner_team_key text
) on commit drop;

insert into demo_match_seed (
  match_key,
  stage_name,
  group_key,
  round_name,
  round_number,
  bracket_position,
  status,
  scheduled_at,
  started_at,
  finished_at,
  best_of,
  team_a_key,
  team_b_key,
  score_a,
  score_b,
  winner_team_key
)
select entries.*
from demo_keys k
cross join lateral (values
  (k.wolves_ravens, k.group_stage, 'a', 'Group Round 1', 1, 1, k.finished_status, timestamptz '2026-06-01 14:00:00+00', timestamptz '2026-06-01 14:05:00+00', timestamptz '2026-06-01 17:05:00+00', 3, k.wolves, k.ravens, 2, 1, k.wolves),
  (k.titans_hunters, k.group_stage, 'a', 'Group Round 1', 1, 2, k.finished_status, timestamptz '2026-06-01 18:00:00+00', timestamptz '2026-06-01 18:04:00+00', timestamptz '2026-06-01 20:20:00+00', 3, k.titans, k.hunters, 2, 0, k.titans),
  (k.wolves_titans, k.group_stage, 'a', 'Group Round 2', 2, 1, k.finished_status, timestamptz '2026-06-02 14:00:00+00', timestamptz '2026-06-02 14:03:00+00', timestamptz '2026-06-02 16:10:00+00', 3, k.wolves, k.titans, 2, 0, k.wolves),
  ('group-ravens-hunters', k.group_stage, 'a', 'Group Round 2', 2, 2, 'scheduled', timestamptz '2026-06-03 18:00:00+00', null, null, 3, k.ravens, k.hunters, 0, 0, null),
  (k.semifinal_one, k.playoffs_stage, null, 'Semifinal', 1, 1, k.finished_status, timestamptz '2026-06-04 16:00:00+00', timestamptz '2026-06-04 16:03:00+00', timestamptz '2026-06-04 18:20:00+00', 3, k.wolves, k.hunters, 2, 0, k.wolves),
  (k.semifinal_two, k.playoffs_stage, null, 'Semifinal', 1, 2, k.finished_status, timestamptz '2026-06-04 19:00:00+00', timestamptz '2026-06-04 19:03:00+00', timestamptz '2026-06-04 22:10:00+00', 3, k.titans, k.ravens, 2, 1, k.titans),
  (k.final_match, k.playoffs_stage, null, 'Final', 2, 1, 'scheduled', timestamptz '2026-06-06 18:00:00+00', null, null, 5, k.wolves, k.titans, 0, 0, null)
) as entries;

insert into public.matches (
  id,
  tournament_id,
  group_id,
  stage_name,
  round_name,
  round_number,
  bracket_position,
  status,
  scheduled_at,
  started_at,
  finished_at,
  best_of,
  team_a_id,
  team_b_id,
  score_a,
  score_b,
  winner_team_id,
  settings,
  notes
)
select
  pg_temp.demo_uuid(k.match_prefix || match_key),
  k.cup_id,
  case when group_key is null then null else pg_temp.demo_uuid('group:demo-cup:' || group_key) end,
  stage_name,
  round_name,
  round_number,
  bracket_position,
  status::public.dotaops_match_status,
  scheduled_at,
  started_at,
  finished_at,
  best_of,
  case when team_a_key is null then null else pg_temp.demo_uuid(k.team_prefix || team_a_key) end,
  case when team_b_key is null then null else pg_temp.demo_uuid(k.team_prefix || team_b_key) end,
  score_a,
  score_b,
  case when winner_team_key is null then null else pg_temp.demo_uuid(k.team_prefix || winner_team_key) end,
  jsonb_build_object('demo', true),
  'Synthetic match seeded for the realistic DotaOps mock dataset.'
from demo_match_seed
cross join demo_keys k
on conflict (id) do update
set group_id = excluded.group_id,
    stage_name = excluded.stage_name,
    round_name = excluded.round_name,
    round_number = excluded.round_number,
    bracket_position = excluded.bracket_position,
    status = excluded.status,
    scheduled_at = excluded.scheduled_at,
    started_at = excluded.started_at,
    finished_at = excluded.finished_at,
    best_of = excluded.best_of,
    team_a_id = excluded.team_a_id,
    team_b_id = excluded.team_b_id,
    score_a = excluded.score_a,
    score_b = excluded.score_b,
    winner_team_id = excluded.winner_team_id,
    settings = excluded.settings,
    notes = excluded.notes,
    updated_at = now();

insert into public.match_slots (
  id,
  match_id,
  slot,
  source_type,
  team_id,
  source_match_id,
  source_registration_id,
  seed_number,
  display_label
)
select
  pg_temp.demo_uuid('match-slot:' || match_key || ':team-a'),
  pg_temp.demo_uuid(k.match_prefix || match_key),
  'team_a'::public.dotaops_match_slot,
  case when match_key = k.final_match then 'winner' else 'seed' end::public.dotaops_match_slot_source,
  case when team_a_key is null then null else pg_temp.demo_uuid(k.team_prefix || team_a_key) end,
  case when match_key = k.final_match then pg_temp.demo_uuid('match:semi-1') else null end,
  case when team_a_key is null then null else pg_temp.demo_uuid(k.cup_registration_prefix || team_a_key) end,
  case when team_a_key is null then null else (select seed_number from demo_team_seed dts where dts.team_key = team_a_key) end,
  case when match_key = k.final_match then 'Winner of semifinal 1' else null end
from demo_match_seed
cross join demo_keys k
where stage_name = k.playoffs_stage
on conflict (match_id, slot) do update
set source_type = excluded.source_type,
    team_id = excluded.team_id,
    source_match_id = excluded.source_match_id,
    source_registration_id = excluded.source_registration_id,
    seed_number = excluded.seed_number,
    display_label = excluded.display_label,
    updated_at = now();

insert into public.match_slots (
  id,
  match_id,
  slot,
  source_type,
  team_id,
  source_match_id,
  source_registration_id,
  seed_number,
  display_label
)
select
  pg_temp.demo_uuid('match-slot:' || match_key || ':team-b'),
  pg_temp.demo_uuid(k.match_prefix || match_key),
  'team_b'::public.dotaops_match_slot,
  case when match_key = k.final_match then 'winner' else 'seed' end::public.dotaops_match_slot_source,
  case when team_b_key is null then null else pg_temp.demo_uuid(k.team_prefix || team_b_key) end,
  case when match_key = k.final_match then pg_temp.demo_uuid('match:semi-2') else null end,
  case when team_b_key is null then null else pg_temp.demo_uuid(k.cup_registration_prefix || team_b_key) end,
  case when team_b_key is null then null else (select seed_number from demo_team_seed dts where dts.team_key = team_b_key) end,
  case when match_key = k.final_match then 'Winner of semifinal 2' else null end
from demo_match_seed
cross join demo_keys k
where stage_name = k.playoffs_stage
on conflict (match_id, slot) do update
set source_type = excluded.source_type,
    team_id = excluded.team_id,
    source_match_id = excluded.source_match_id,
    source_registration_id = excluded.source_registration_id,
    seed_number = excluded.seed_number,
    display_label = excluded.display_label,
    updated_at = now();

create temporary table demo_game_seed (
  game_key text primary key,
  match_key text not null,
  game_number integer not null,
  radiant_team_key text not null,
  dire_team_key text not null,
  winner_team_key text not null,
  dota_match_id text not null,
  duration_seconds integer not null,
  started_at timestamptz not null
) on commit drop;

insert into demo_game_seed (
  game_key,
  match_key,
  game_number,
  radiant_team_key,
  dire_team_key,
  winner_team_key,
  dota_match_id,
  duration_seconds,
  started_at
)
select entries.*
from demo_keys k
cross join lateral (values
  ('gwr-1', k.wolves_ravens, 1, k.wolves, k.ravens, k.wolves, '9100000001', 2250, timestamptz '2026-06-01 14:05:00+00'),
  ('gwr-2', k.wolves_ravens, 2, k.ravens, k.wolves, k.ravens, '9100000002', 2410, timestamptz '2026-06-01 15:05:00+00'),
  ('gwr-3', k.wolves_ravens, 3, k.wolves, k.ravens, k.wolves, '9100000003', 2110, timestamptz '2026-06-01 16:15:00+00'),
  ('gth-1', k.titans_hunters, 1, k.titans, k.hunters, k.titans, '9100000004', 1980, timestamptz '2026-06-01 18:04:00+00'),
  ('gth-2', k.titans_hunters, 2, k.hunters, k.titans, k.titans, '9100000005', 2160, timestamptz '2026-06-01 19:08:00+00'),
  ('gwt-1', k.wolves_titans, 1, k.wolves, k.titans, k.wolves, '9100000006', 2050, timestamptz '2026-06-02 14:03:00+00'),
  ('gwt-2', k.wolves_titans, 2, k.titans, k.wolves, k.wolves, '9100000007', 2250, timestamptz '2026-06-02 15:05:00+00'),
  ('s1-1', k.semifinal_one, 1, k.wolves, k.hunters, k.wolves, '9100000008', 2320, timestamptz '2026-06-04 16:03:00+00'),
  ('s1-2', k.semifinal_one, 2, k.hunters, k.wolves, k.wolves, '9100000009', 2460, timestamptz '2026-06-04 17:07:00+00'),
  ('s2-1', k.semifinal_two, 1, k.titans, k.ravens, k.ravens, '9100000010', 2550, timestamptz '2026-06-04 19:03:00+00'),
  ('s2-2', k.semifinal_two, 2, k.ravens, k.titans, k.titans, '9100000011', 2370, timestamptz '2026-06-04 20:07:00+00'),
  ('s2-3', k.semifinal_two, 3, k.titans, k.ravens, k.titans, '9100000012', 2680, timestamptz '2026-06-04 21:04:00+00')
) as entries;

insert into public.match_games (
  id,
  match_id,
  game_number,
  status,
  import_status,
  dota_match_id,
  radiant_team_id,
  dire_team_id,
  winner_team_id,
  duration_seconds,
  started_at,
  finished_at,
  raw_summary,
  raw_response,
  normalized_payload,
  radiant_win,
  game_mode,
  lobby_type,
  radiant_score,
  dire_score,
  winner_side
)
select
  pg_temp.demo_uuid(k.game_prefix || game_key),
  pg_temp.demo_uuid(k.match_prefix || match_key),
  game_number,
  k.finished_status::public.dotaops_match_status,
  k.ready_status,
  dota_match_id,
  pg_temp.demo_uuid(k.team_prefix || radiant_team_key),
  pg_temp.demo_uuid(k.team_prefix || dire_team_key),
  pg_temp.demo_uuid(k.team_prefix || winner_team_key),
  duration_seconds,
  started_at,
  started_at + (duration_seconds || ' seconds')::interval,
  jsonb_build_object('demo', true, k.match_id_field, dota_match_id),
  k.source_metadata,
  jsonb_build_object('demo', true, 'playersNormalized', 10, 'durationSeconds', duration_seconds),
  winner_team_key = radiant_team_key,
  22,
  1,
  case when winner_team_key = radiant_team_key then 42 else 28 end,
  case when winner_team_key = dire_team_key then 42 else 28 end,
  case when winner_team_key = radiant_team_key then 'RADIANT' else 'DIRE' end
from demo_game_seed
cross join demo_keys k
on conflict (id) do update
set match_id = excluded.match_id,
    game_number = excluded.game_number,
    status = excluded.status,
    import_status = excluded.import_status,
    dota_match_id = excluded.dota_match_id,
    radiant_team_id = excluded.radiant_team_id,
    dire_team_id = excluded.dire_team_id,
    winner_team_id = excluded.winner_team_id,
    duration_seconds = excluded.duration_seconds,
    started_at = excluded.started_at,
    finished_at = excluded.finished_at,
    raw_summary = excluded.raw_summary,
    raw_response = excluded.raw_response,
    normalized_payload = excluded.normalized_payload,
    radiant_win = excluded.radiant_win,
    game_mode = excluded.game_mode,
    lobby_type = excluded.lobby_type,
    radiant_score = excluded.radiant_score,
    dire_score = excluded.dire_score,
    winner_side = excluded.winner_side,
    updated_at = now();

insert into public.match_imports (
  id,
  match_id,
  match_game_id,
  dota_match_id,
  status,
  requested_by,
  raw_response,
  normalized_payload,
  source,
  attempt_count,
  requested_at,
  started_at,
  completed_at,
  metadata
)
select
  pg_temp.demo_uuid(k.import_prefix || game_key),
  pg_temp.demo_uuid(k.match_prefix || match_key),
  pg_temp.demo_uuid(k.game_prefix || game_key),
  dota_match_id,
  k.ready_status,
  k.organizer_id,
  jsonb_build_object('demo', true, k.match_id_field, dota_match_id),
  jsonb_build_object('demo', true, 'normalizedAt', (started_at + k.normalization_delay)),
  'demo-seed',
  1,
  started_at + interval '2 minutes',
  started_at + interval '3 minutes',
  started_at + k.normalization_delay,
  k.source_metadata
from demo_game_seed
cross join demo_keys k
on conflict (id) do update
set match_id = excluded.match_id,
    match_game_id = excluded.match_game_id,
    dota_match_id = excluded.dota_match_id,
    status = excluded.status,
    requested_by = excluded.requested_by,
    raw_response = excluded.raw_response,
    normalized_payload = excluded.normalized_payload,
    source = excluded.source,
    attempt_count = excluded.attempt_count,
    requested_at = excluded.requested_at,
    started_at = excluded.started_at,
    completed_at = excluded.completed_at,
    metadata = excluded.metadata,
    error_message = null,
    updated_at = now();

insert into public.match_import_events (
  id,
  match_import_id,
  status,
  message,
  payload,
  created_by,
  created_at
)
select
  pg_temp.demo_uuid('match-import-event:' || game_key || ':ready'),
  pg_temp.demo_uuid(k.import_prefix || game_key),
  k.ready_status,
  'Match import normalized successfully for the mock dataset.',
  jsonb_build_object('demo', true, k.match_id_field, dota_match_id),
  k.organizer_id,
  started_at + k.normalization_delay
from demo_game_seed
cross join demo_keys k
on conflict (id) do update
set match_import_id = excluded.match_import_id,
    status = excluded.status,
    message = excluded.message,
    payload = excluded.payload,
    created_by = excluded.created_by,
    created_at = excluded.created_at;

insert into public.match_players (
  id,
  match_import_id,
  match_id,
  match_game_id,
  team_id,
  profile_id,
  hero_id,
  dota_hero_id,
  steam_account_id,
  dota_account_id,
  player_slot,
  is_radiant,
  team_side,
  is_winner,
  kills,
  deaths,
  assists,
  last_hits,
  denies,
  gold_per_min,
  xp_per_min,
  net_worth,
  hero_damage,
  tower_damage,
  hero_healing,
  level,
  duration_seconds,
  lane_role,
  item_ids,
  items,
  benchmarks,
  raw_player
)
select
  pg_temp.demo_uuid('match-player:' || g.game_key || ':' || p.profile_key),
  pg_temp.demo_uuid(k.import_prefix || g.game_key),
  pg_temp.demo_uuid(k.match_prefix || g.match_key),
  pg_temp.demo_uuid(k.game_prefix || g.game_key),
  pg_temp.demo_uuid(k.team_prefix || p.team_key),
  pg_temp.demo_uuid(k.profile_prefix || p.profile_key),
  h.id,
  h.dota_hero_id,
  p.dota_account_id::text,
  p.dota_account_id,
  case when p.team_key = g.radiant_team_key then p.slot_order - 1 else 127 + p.slot_order end,
  p.team_key = g.radiant_team_key,
  case when p.team_key = g.radiant_team_key then 'RADIANT' else 'DIRE' end,
  p.team_key = g.winner_team_key,
  case
    when p.profile_key = k.wolves_captain and p.team_key = g.winner_team_key then 18 + g.game_number
    when p.team_key = g.winner_team_key and p.slot_order = 1 then 11 + g.game_number
    when p.team_key = g.winner_team_key then 6 + p.slot_order + g.game_number
    when p.profile_key = k.ravens_mid then 2 + g.game_number
    else 2 + p.slot_order
  end,
  case
    when p.profile_key = k.wolves_captain and p.team_key = g.winner_team_key then 1
    when p.profile_key = k.ravens_mid then 12
    when p.team_key = g.winner_team_key then 1 + (p.slot_order % 2)
    else 5 + p.slot_order
  end,
  case
    when p.profile_key = k.wolves_captain and p.team_key = g.winner_team_key then 14 + g.game_number
    when p.team_key = g.winner_team_key then 10 + p.slot_order + g.game_number
    else 5 + p.slot_order
  end,
  case when p.slot_order in (1, 2) then 180 + (g.game_number * 8) + (p.slot_order * 15) else 45 + (p.slot_order * 8) end,
  case when p.slot_order in (1, 2) then 12 + p.slot_order else 3 + p.slot_order end,
  case when p.team_key = g.winner_team_key then 520 + (p.slot_order * 22) else 380 + (p.slot_order * 18) end,
  case when p.team_key = g.winner_team_key then 610 + (p.slot_order * 20) else 430 + (p.slot_order * 17) end,
  case when p.team_key = g.winner_team_key then 18000 + (p.slot_order * 900) else 11500 + (p.slot_order * 700) end,
  case when p.team_key = g.winner_team_key then 26000 + (p.slot_order * 1200) else 14500 + (p.slot_order * 900) end,
  case when p.slot_order = 1 and p.team_key = g.winner_team_key then 4200 else 800 + (p.slot_order * 300) end,
  case when p.slot_order >= 4 then 2200 + (p.slot_order * 250) else 250 end,
  case when p.team_key = g.winner_team_key then 24 else 18 end,
  g.duration_seconds,
  -- match_players.lane_role holds OpenDota's lane role since V39: positions 1 and 5 share the safe lane,
  -- position 2 plays mid, positions 3 and 4 the off lane.
  case p.slot_order when 1 then 'safe' when 2 then 'mid' when 3 then 'off' when 4 then 'off' else 'safe' end,
  array[50 + p.slot_order, 100 + p.slot_order, 150 + p.slot_order],
  jsonb_build_object('item_0', 50 + p.slot_order, 'item_1', 100 + p.slot_order, 'item_2', 150 + p.slot_order),
  jsonb_build_object('demo', true, 'laneEfficiency', case when p.team_key = g.winner_team_key then 'high' else 'contested' end),
  jsonb_build_object('demo', true, 'profileKey', p.profile_key, 'gameKey', g.game_key)
from demo_game_seed g
cross join demo_keys k
join demo_profile_seed p
  on p.team_key in (g.radiant_team_key, g.dire_team_key)
join public.heroes h
  on h.dota_hero_id = case
    when p.slot_order = 1 then 74
    when p.slot_order = 2 and g.game_number % 2 = 0 then 11
    when p.slot_order = 2 then 14
    when p.slot_order = 3 then 2
    when p.slot_order = 4 and g.game_number % 2 = 0 then 25
    when p.slot_order = 4 then 5
    when p.slot_order = 5 then 86
    else 8
  end
on conflict (id) do update
set match_import_id = excluded.match_import_id,
    match_id = excluded.match_id,
    match_game_id = excluded.match_game_id,
    team_id = excluded.team_id,
    profile_id = excluded.profile_id,
    hero_id = excluded.hero_id,
    dota_hero_id = excluded.dota_hero_id,
    steam_account_id = excluded.steam_account_id,
    dota_account_id = excluded.dota_account_id,
    player_slot = excluded.player_slot,
    is_radiant = excluded.is_radiant,
    team_side = excluded.team_side,
    is_winner = excluded.is_winner,
    kills = excluded.kills,
    deaths = excluded.deaths,
    assists = excluded.assists,
    last_hits = excluded.last_hits,
    denies = excluded.denies,
    gold_per_min = excluded.gold_per_min,
    xp_per_min = excluded.xp_per_min,
    net_worth = excluded.net_worth,
    hero_damage = excluded.hero_damage,
    tower_damage = excluded.tower_damage,
    hero_healing = excluded.hero_healing,
    level = excluded.level,
    duration_seconds = excluded.duration_seconds,
    lane_role = excluded.lane_role,
    item_ids = excluded.item_ids,
    items = excluded.items,
    benchmarks = excluded.benchmarks,
    raw_player = excluded.raw_player,
    updated_at = now();

insert into public.team_invitations (
  id,
  team_id,
  inviter_profile_id,
  invitee_profile_id,
  invitee_email,
  proposed_role,
  status,
  token_hash,
  expires_at
)
values
  (
    pg_temp.demo_uuid('team-invitation:radiant-wolves:player-30'),
    pg_temp.demo_uuid('team:radiant-wolves'),
    pg_temp.demo_uuid('profile:player-01'),
    pg_temp.demo_uuid('profile:player-30'),
    'demo.player30@dotaops.local',
    (select support_role from demo_keys)::public.dotaops_team_member_role,
    (select pending from demo_keys)::public.dotaops_invitation_status,
    null,
    -- Relative to the day of the seed: a fixed date in the past breaks team_invitations_expiry_after_create.
    now() + interval '14 days'
  )
on conflict (id) do update
set team_id = excluded.team_id,
    inviter_profile_id = excluded.inviter_profile_id,
    invitee_profile_id = excluded.invitee_profile_id,
    invitee_email = excluded.invitee_email,
    proposed_role = excluded.proposed_role,
    status = excluded.status,
    token_hash = null,
    expires_at = excluded.expires_at,
    accepted_at = null,
    updated_at = now();

insert into public.team_join_requests (
  id,
  team_id,
  requester_profile_id,
  message,
  status,
  resolved_at,
  resolved_by_profile_id
)
values
  (
    pg_temp.demo_uuid('team-join-request:midlane-mages:radiant-wolves'),
    pg_temp.demo_uuid('team:midlane-mages'),
    pg_temp.demo_uuid('profile:player-05'),
    'I can cover hard support this weekend and have updated my availability.',
    (select pending from demo_keys)::public.dotaops_team_join_request_status,
    null,
    null
  )
on conflict (id) do update
set team_id = excluded.team_id,
    requester_profile_id = excluded.requester_profile_id,
    message = excluded.message,
    status = excluded.status,
    resolved_at = null,
    resolved_by_profile_id = null,
    updated_at = now();

select private.refresh_dotaops_analytics();

commit;
