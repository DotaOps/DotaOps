-- #153: a profile is an active member of at most one team, enforced by the database.
-- The services already check this and lock the profile row first; the index below is the rule that still holds
-- when a code path forgets to. Existing duplicates are resolved first. Each step reports how many rows it changed
-- (visible in the Flyway log as NOTICE lines).

do $$
declare
  changed integer;
begin
  -- 1. A row that is active but has a leave time is treated as left.
  update public.team_members
  set is_active = false,
      updated_at = now()
  where is_active
    and left_at is not null;
  get diagnostics changed = row_count;
  raise notice 'V46: % active memberships had left_at set and were deactivated', changed;

  -- 2. Disbanding deactivates the roster (TeamMemberRepository.deactivateAllActiveByTeamId). Rows left active
  --    in a disbanded team are closed at the disband time, as the service would have done.
  update public.team_members tm
  set is_active = false,
      left_at = t.disbanded_at,
      updated_at = now()
  from public.teams t
  where t.id = tm.team_id
    and t.disbanded_at is not null
    and tm.is_active;
  get diagnostics changed = row_count;
  raise notice 'V46: % active memberships in disbanded teams were deactivated', changed;

  -- 3. A profile still active in several teams keeps one membership: the team it captains, then the newest
  --    join. The others are closed now, so the history stays and the profile leaves those rosters.
  with ranked as (
    select
      tm.id,
      row_number() over (
        partition by tm.profile_id
        order by
          (t.captain_profile_id = tm.profile_id) desc,
          tm.joined_at desc,
          tm.id desc
      ) as position
    from public.team_members tm
    join public.teams t on t.id = tm.team_id
    where tm.is_active
  )
  update public.team_members tm
  set is_active = false,
      left_at = now(),
      updated_at = now()
  from ranked
  where ranked.id = tm.id
    and ranked.position > 1;
  get diagnostics changed = row_count;
  raise notice 'V46: % duplicate active memberships were deactivated (one team kept per profile)', changed;

  -- A team whose captain lost the membership above is reported; its captain must be changed by hand.
  select count(*)
  into changed
  from public.teams t
  where t.disbanded_at is null
    and t.captain_profile_id is not null
    and not exists (
      select 1
      from public.team_members tm
      where tm.team_id = t.id
        and tm.profile_id = t.captain_profile_id
        and tm.is_active
    );
  raise notice 'V46: % active teams have a captain without an active membership', changed;
end
$$;

create unique index team_members_one_active_team_per_profile_idx
  on public.team_members(profile_id)
  where is_active;

comment on index public.team_members_one_active_team_per_profile_idx is
  'A profile is an active member of at most one team (#153). Services map a violation to 409 ACTIVE_TEAM_CONFLICT.';
