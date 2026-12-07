-- #155: every audit row says who acted, in which role, from where and in which request; more business tables are
-- audited; secrets and raw provider payloads stay out of the snapshots; and the log is append-only.
--
-- The backend sets the actor at the start of every transaction (AuditingTransactionManager) with set_config(..., true),
-- so the values end with the transaction and never reach the next user of a pooled connection.

-- 1. Who acted --------------------------------------------------------------------------------------------------------

alter table public.audit_log
  add column if not exists actor_role text,
  add column if not exists actor_origin text,
  add column if not exists actor_label text,
  add column if not exists correlation_id text;

comment on column public.audit_log.actor_role is
  'The acting profile''s platform role (player, organizer, admin), or system for background work.';
comment on column public.audit_log.actor_origin is
  'api (a request), worker (a background job), replay (the replay loader), or null when nothing set the actor.';
comment on column public.audit_log.actor_label is 'The background job that acted, for example match-import-worker.';
comment on column public.audit_log.correlation_id is 'The request id (X-Request-Id) of the request that made the change.';

-- 2. What goes into a snapshot -----------------------------------------------------------------------------------------

-- Values of these columns are replaced by "[redacted]": secrets, contact details and raw provider payloads. The key
-- stays, so the log still shows that the column was set. AuditIntegrationTest checks that every audited
-- column whose name looks sensitive is in this list.
create or replace function private.audit_snapshot(row_data jsonb)
returns jsonb
language sql
immutable
set search_path = ''
as $$
  select coalesce(jsonb_object_agg(
           entry.key,
           case
             when entry.key = any (array[
               'token_hash', 'claim_token', 'email', 'invitee_email', 'contact_email', 'metadata', 'payload',
               'raw_response', 'normalized_payload', 'raw_summary', 'raw_player'
             ]) and entry.value <> 'null'::jsonb then to_jsonb('[redacted]'::text)
             else entry.value
           end),
         '{}'::jsonb)
  from jsonb_each(row_data) entry
$$;

create or replace function private.write_audit_log()
returns trigger
language plpgsql
security definer
set search_path = public
as $$
declare
  audit_record_id uuid;
  audit_actor_auth_user_id uuid;
  audit_actor_profile_id uuid;
begin
  audit_record_id = nullif(coalesce(to_jsonb(new)->>'id', to_jsonb(old)->>'id'), '')::uuid;
  audit_actor_auth_user_id = nullif(coalesce(current_setting('request.dotaops.auth_user_id', true), ''), '')::uuid;

  if audit_actor_auth_user_id is null then
    audit_actor_auth_user_id = (select auth.uid());
  end if;

  audit_actor_profile_id = nullif(coalesce(current_setting('request.dotaops.profile_id', true), ''), '')::uuid;

  if audit_actor_profile_id is null then
    audit_actor_profile_id = private.current_profile_id();
  end if;

  insert into public.audit_log (
    actor_auth_user_id,
    actor_profile_id,
    actor_role,
    actor_origin,
    actor_label,
    correlation_id,
    table_name,
    record_id,
    action,
    previous_row,
    new_row
  )
  values (
    audit_actor_auth_user_id,
    audit_actor_profile_id,
    nullif(current_setting('request.dotaops.actor_role', true), ''),
    nullif(current_setting('request.dotaops.actor_origin', true), ''),
    nullif(current_setting('request.dotaops.actor_label', true), ''),
    nullif(current_setting('request.dotaops.correlation_id', true), ''),
    tg_table_schema || '.' || tg_table_name,
    audit_record_id,
    lower(tg_op)::public.dotaops_audit_action,
    case when tg_op in ('UPDATE', 'DELETE') then private.audit_snapshot(to_jsonb(old)) else null end,
    case when tg_op in ('INSERT', 'UPDATE') then private.audit_snapshot(to_jsonb(new)) else null end
  );

  return coalesce(new, old);
end;
$$;

revoke execute on function private.audit_snapshot(jsonb) from public, anon, authenticated;
revoke execute on function private.write_audit_log() from public, anon, authenticated;
grant execute on function private.audit_snapshot(jsonb), private.write_audit_log() to service_role;

-- 3. Coverage ---------------------------------------------------------------------------------------------------------

-- Already audited since V2, V31, V32 and V44: profiles, teams, team_members, tournaments, tournament_registrations,
-- tournament_staff, matches, match_games, match_imports, match_players.

do $$
declare
  audited text;
begin
  foreach audited in array array[
    'team_invitations', 'team_join_requests', 'team_manual_players', 'tournament_registration_members',
    'tournament_groups', 'tournament_group_teams', 'match_slots', 'heroes'
  ]
  loop
    execute format('drop trigger if exists %I on public.%I', 'audit_' || audited, audited);
    execute format(
      'create trigger %I after insert or update or delete on public.%I '
        || 'for each row execute function private.write_audit_log()',
      'audit_' || audited, audited);
  end loop;
end
$$;

-- Queues are audited by their lifecycle, not by every claim and lease renewal of a worker.
drop trigger if exists audit_match_imports on public.match_imports;
create trigger audit_match_imports
  after insert or delete on public.match_imports
  for each row execute function private.write_audit_log();
create trigger audit_match_imports_status
  after update on public.match_imports
  for each row
  when (old.status is distinct from new.status
        or old.match_id is distinct from new.match_id
        or old.match_game_id is distinct from new.match_game_id)
  execute function private.write_audit_log();

drop trigger if exists audit_notification_outbox on public.notification_outbox;
drop trigger if exists audit_notification_outbox_status on public.notification_outbox;
create trigger audit_notification_outbox
  after insert or delete on public.notification_outbox
  for each row execute function private.write_audit_log();
create trigger audit_notification_outbox_status
  after update on public.notification_outbox
  for each row
  when (old.status is distinct from new.status or old.read_at is distinct from new.read_at)
  execute function private.write_audit_log();

-- 4. Append-only ------------------------------------------------------------------------------------------------------

-- No role changes or deletes audit history. A deliberate cleanup (hosted-demo.md §2.4) runs in a transaction that
-- first sets: select set_config('dotaops.audit_maintenance', 'on', true);
create or replace function private.refuse_audit_log_change()
returns trigger
language plpgsql
set search_path = ''
as $$
begin
  if coalesce(current_setting('dotaops.audit_maintenance', true), '') = 'on' then
    return coalesce(old, new);
  end if;
  raise exception 'audit_log is append-only'
    using errcode = 'insufficient_privilege',
          hint = 'A deliberate cleanup sets dotaops.audit_maintenance to on for its transaction.';
end;
$$;

revoke execute on function private.refuse_audit_log_change() from public, anon, authenticated;

drop trigger if exists audit_log_append_only on public.audit_log;
create trigger audit_log_append_only
  before update or delete on public.audit_log
  for each row execute function private.refuse_audit_log_change();

drop trigger if exists audit_log_no_truncate on public.audit_log;
create trigger audit_log_no_truncate
  before truncate on public.audit_log
  for each statement execute function private.refuse_audit_log_change();

revoke update, delete, truncate on public.audit_log from service_role;
