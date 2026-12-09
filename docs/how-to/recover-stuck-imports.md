# Recover stuck or failed imports

What to do when games stay "Queued" or "Importing…", or end as "Failed".

> **Status:** current · **Tested:** 9 December 2026 on a local stack at `f24a113`. Not run on the hosted demo.

## In short

- **A running worker repairs most cases by itself.** It takes back a claim whose time ran out, on its next look.
- **A failed import needs a person.** Fix the cause, then press Retry. A retry starts the attempts from zero.
- Never change an import row by hand. The retry request does everything that is needed.

## First: what state is it in?

Run this read-only query, in the Supabase SQL editor or with `psql`:

```sql
select status, coalesce(error_code, '-') as error_code, count(*),
       min(next_attempt_at) filter (where status = 'queued') as oldest_due
from public.match_imports
group by 1, 2
order by 1, 2;
```

| You see | It means | Go to |
| --- | --- | --- |
| `queued` rows with an `oldest_due` minutes in the past | Nothing is taking work | [Nothing is processed](#nothing-is-processed) |
| `processing` rows that do not change | A worker died after its claim | [Stuck in processing](#stuck-in-processing) |
| `error` rows | The import gave up | [Failed imports](#failed-imports) |
| `queued` rows with an `oldest_due` in the future | A retry is waiting for its time | Nothing to do |

## Nothing is processed

1. Check that the backend is up: `GET /actuator/health/readiness` answers `200`.
2. Check the setting `DOTAOPS_IMPORT_WORKER_ENABLED`. With `false`, imports are accepted and never processed.
3. Set it to `true` (or remove it) and restart the backend.

In the test, two imports waited while the worker was off. Both were processed within ten seconds of the restart.

## Stuck in processing

A row is stuck when its claim ended more than two minutes ago:

```sql
select id, dota_match_id, attempt_count, lease_expires_at, correlation_id
from public.match_imports
where status = 'processing' and lease_expires_at < now() - interval '2 minutes';
```

- **A worker is running:** wait. It takes the row back on its next look, and the import continues as a new attempt.
- **No worker is running:** follow [Nothing is processed](#nothing-is-processed).
- **The row keeps coming back:** after 5 attempts it ends as `error` with the code `PROCESSING_ABANDONED`. Read the
  backend log for that `correlation_id` to find what kills the worker, then retry.

## Failed imports

List what failed in the last day:

```sql
select id, dota_match_id, error_code, attempt_count, left(error_message, 80) as error, updated_at
from public.match_imports
where status = 'error' and updated_at > now() - interval '1 day'
order by updated_at desc;
```

| `error_code` | Fix before the retry |
| --- | --- |
| `MATCH_NOT_FOUND` | Check the Dota match ID. A retry of a wrong ID fails again |
| `RATE_LIMITED`, `PROVIDER_UNAVAILABLE`, `PROVIDER_TIMEOUT` | Wait until OpenDota answers again; set `OPENDOTA_API_KEY` if it happens often |
| `INVALID_PROVIDER_RESPONSE` | Read the import's events; the payload may have changed |
| `SIDE_RESOLUTION_FAILED`, `SIDE_CONFLICT` | The organizer picks the sides on the match; see [Sides](../features/match-import-sides.md) |
| `PROCESSING_ABANDONED` | Find the crash in the log first |

The history of one import:

```sql
select created_at, status, message
from public.match_import_events
where match_import_id = '<id>'
order by created_at;
```

## Retry

| Who | How |
| --- | --- |
| The organizer of the tournament | Open the match under **Matches**; the failed game has a **Retry** button |
| An admin | `POST /api/match-imports/{id}/retry` with the admin's bearer token |

- A retry sets the import to `queued` with zero attempts.
- A retry of an import that is already `queued` or `processing` changes nothing.
- Only an admin or a manager of the linked tournament may retry. Anyone else gets `404`.

## Check that it worked

- The first query shows no old `queued` row and no stuck `processing` row.
- The import's events end with `ready`.
- The game appears on its page under `/stats/matches/<Dota match ID>`, if its tournament is public.

## If it fails

| Symptom | Cause | Fix |
| --- | --- | --- |
| Every import fails with `RATE_LIMITED` | Too many calls to OpenDota | Wait; the delays grow up to 30 minutes |
| The retry answers `404` | The caller does not manage that tournament | Use the organizer's account or an admin |
| The retry answers `429` | The caller sent too many import requests | Wait a minute |
| A game is imported but has no advanced data | OpenDota has not parsed it | See [Match import](../features/match-import.md) |

## How this page was checked

On a fresh local stack with the demo seed, with one seeded player changed to an admin in that database:

- Two imports were requested with the worker off. They stayed `queued`; after the restart both finished.
- One row was set to `processing` with an ended claim, as a dead worker leaves it. The worker finished it as
  attempt 2.
- The same row with 5 attempts ended as `PROCESSING_ABANDONED`. An admin retry imported it as attempt 1.
- A game that does not exist ended as `MATCH_NOT_FOUND`; the retry queued it and it failed again.
- A retry by an organizer who does not manage the import answered `404`.

The Retry button in the interface and the provider errors (`RATE_LIMITED` and the others) were not reproduced.

## Related

- [Failures and retries](../features/match-import-failures.md): what each error code means
- [Import settings](../features/match-import-settings.md): attempts, delays and the claim time
- [observability.md](../reference/observability.md), section 7: the alerts that lead here
