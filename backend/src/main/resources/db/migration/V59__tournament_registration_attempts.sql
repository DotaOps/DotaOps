-- One current application per team and tournament. Existing applications are attempt one.
alter table public.tournament_registrations
    add column attempt smallint not null default 1
        constraint tournament_registration_attempt_range check (attempt in (1, 2));

-- Resolve existing inbox requests that have already received an organizer decision.
update public.notification_outbox n
set read_at = now(), updated_at = now()
from public.tournament_registrations r
join public.tournaments t on t.id = r.tournament_id
where n.recipient_profile_id = t.organizer_profile_id
  and n.channel = 'in_app'
  and n.type = 'team_application_submitted'
  and n.read_at is null
  and n.payload ->> 'registrationId' = r.id::text
  and r.status <> 'pending';
