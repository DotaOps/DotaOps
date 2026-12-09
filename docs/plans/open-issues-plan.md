# Plan for the open issues: player, public and platform

Made on 7 December 2026 from the 37 open issues in [DotaOps/DotaOps](https://github.com/DotaOps/DotaOps/issues) and a pass over the code on `development` (11517f5). It was updated the same day for Filip's commits up to 130b18f: registration, team and Steam sign-in work (c983d44, 88de05a, merged to `main` in PR #189), and groups, staff, brackets, private tournaments and import fixes (b3d2353, 251b9e1, 130b18f, so far on `development` only). They close part of #150–#152, #145 and #155. It plans **34 issues**: the 31 that are not about organizer or admin features, and three organizer bugs that can corrupt tournament data (#150–#152). The other 3 organizer or admin issues, and the admin half of #175, are in [Set aside](#set-aside-organizer-and-admin) at the end.

- Each issue's own checklist ("Merila sprejema") stays the acceptance test. This plan adds what is already built, the steps, and how to prove the work is done.
- Sizes are rough, for one person full-time: **S** is 1–2 days, **M** 3–5 days, **L** 1–2 weeks.
- All 34 together come to roughly **31 weeks**. What needs your decision is collected in [Decisions for you](#decisions-for-you).

## Order

| Wave | # | Issue | What | Size | Needs first |
| --- | --- | --- | --- | --- | --- |
| **0 Demo** (~½ week) | 1 | [#185](https://github.com/DotaOps/DotaOps/issues/185) | Finish the clean demo release | S | – |
| **1 Safety** (~6 weeks) | 2 | [#148](https://github.com/DotaOps/DotaOps/issues/148) | Dependency vulnerabilities | S | – |
| | 3 | [#153](https://github.com/DotaOps/DotaOps/issues/153) | One active team per player, enforced by the database | S | – |
| | 4 | [#156](https://github.com/DotaOps/DotaOps/issues/156) | Atomic notification outbox with a worker | M | – |
| | 5 | [#150](https://github.com/DotaOps/DotaOps/issues/150) | Serialize registration approval | S | #156 |
| | 6 | [#151](https://github.com/DotaOps/DotaOps/issues/151) | Serialize match status changes | S–M | – |
| | 7 | [#152](https://github.com/DotaOps/DotaOps/issues/152) | Serialize bracket generation and advancement | S–M | #150, #151 |
| | 8 | [#147](https://github.com/DotaOps/DotaOps/issues/147) | Steam session, logout, CSRF, rate limit | M | – |
| | 9 | [#145](https://github.com/DotaOps/DotaOps/issues/145) | Public privacy and function grants | M | – |
| | 10 | [#149](https://github.com/DotaOps/DotaOps/issues/149) | Security regression tests | M | #145, #147, #153 |
| **2 Foundations** (~5 weeks) | 11 | [#158](https://github.com/DotaOps/DotaOps/issues/158) | Full hero catalog on every database | S–M | – |
| | 12 | [#155](https://github.com/DotaOps/DotaOps/issues/155) | Audit actor and coverage | M | #156 |
| | 13 | [#154](https://github.com/DotaOps/DotaOps/issues/154) | One canonical tournament and match API, public side | M | – |
| | 14 | [#182](https://github.com/DotaOps/DotaOps/issues/182) | OpenAPI | M | #154 |
| | 15 | [#161](https://github.com/DotaOps/DotaOps/issues/161) | Analytics filters, URL and scope | M | – |
| | 16 | [#168](https://github.com/DotaOps/DotaOps/issues/168) | Query budget and N+1 | M | – |
| **3 Features** (~9½ weeks) | 17 | [#180](https://github.com/DotaOps/DotaOps/issues/180) | One safe upload pipeline | M | – |
| | 18 | [#178](https://github.com/DotaOps/DotaOps/issues/178) | Team management UI | M–L | #180, #153 |
| | 19 | [#173](https://github.com/DotaOps/DotaOps/issues/173) | Match (series) analytics | M | #154 |
| | 20 | [#177](https://github.com/DotaOps/DotaOps/issues/177) | Public team, player and match pages | M | #154, #173 |
| | 21 | [#171](https://github.com/DotaOps/DotaOps/issues/171) | Tournament analytics | M | #168 |
| | 22 | [#166](https://github.com/DotaOps/DotaOps/issues/166) | Hero analytics V2 | M | #158, #161 |
| | 23 | [#176](https://github.com/DotaOps/DotaOps/issues/176) | Email and Discord delivery (Discord as direct messages) | L | #156 |
| | 24 | [#175](https://github.com/DotaOps/DotaOps/issues/175) | Notification inbox, player half | S–M | #156 |
| | 25 | [#174](https://github.com/DotaOps/DotaOps/issues/174) | Insight feed with confidence | M–L | #166, #171, #173 |
| | 26 | [#181](https://github.com/DotaOps/DotaOps/issues/181) | UX, accessibility, no fake values | M–L | – |
| **4 Quality and ops** (~6½ weeks) | 27 | [#28](https://github.com/DotaOps/DotaOps/issues/28) | Frontend tests in CI | M–L | – |
| | 28 | [#183](https://github.com/DotaOps/DotaOps/issues/183) | Backend concurrency and recovery tests | M–L | #149, #150–#153, #155, #156, #180 |
| | 29 | [#184](https://github.com/DotaOps/DotaOps/issues/184) | Observability | M | – |
| | 30 | [#30](https://github.com/DotaOps/DotaOps/issues/30) | Staging, CD, backup and restore | L | #184 |
| | 31 | [#32](https://github.com/DotaOps/DotaOps/issues/32) | Docs and diagrams | M | #182, #30 |
| **5 Releases** (~3½ weeks) | 32 | [#186](https://github.com/DotaOps/DotaOps/issues/186) | Beta release | L | Waves 1–4 and the set-aside issues |
| | 33 | [#187](https://github.com/DotaOps/DotaOps/issues/187) | Production 1.0 | M | #186 |
| | 34 | [#34](https://github.com/DotaOps/DotaOps/issues/34) | Draft simulation and prediction | L | #158; last by its own text |

Why this order:

- Wave 0 is what the defense shows.
- Wave 1 fixes what can leak data, corrupt tournament data or lose a notification. #153 and #150–#152 share one pattern: a lock or a database rule, then a concurrency test.
- Wave 2 settles the contracts the features build on.
- Wave 3 is the visible product.
- Wave 4 makes it safe to run.
- Wave 5 releases it.

If the defense comes first: do wave 0. Then do only two pieces of wave 3 early: the fake values on demo pages (#181), and the links from tournaments to team and player pages (#177).

## Wave 0: finish the demo

### #185 (49) Clean demo release · S

**Already there**

- The hosted demo runs from `main`: Supabase project DotaOps-demo, the Render backend and the Vercel frontend ([hosted-demo.md](../how-to/hosted-demo.md)).
- The first load passed its fingerprint check (21 parts), so the data is the clean replay with no integration test rows.
- 163 pro player logins exist. The keep-alive ping keeps the backend awake (hosted-demo §4.5).
- [demo-script.md](../how-to/demo-script.md) exists.

**Steps**

1. Connect auto-deploy: Render to `DotaOps/DotaOps` on `main` with the build filters cleared, and Vercel through its Git link. Push a small commit to `main` and check that both redeploy.
2. Finish the organizer login and the second load (hosted-demo §4.3, steps 3–4). This is the one organizer step, already underway from the hosting work.
3. Run the hosted checks in §4.3 step 5 and record them in [analytics-validation-results.md](../evidence/analytics-validation-results.md): the API recompute, the public stats recomputes, guest Cypress and latency.
4. Remove the fake or stale bits on demo routes:
   - "Latency: 24ms" on the login form (`components/auth/login-form.tsx:175`).

   c983d44 already removed the old avatar message "Backend upload endpoint is not available yet".

   Leave Draft Simulation out of the demo script; the issue allows that.
5. Write the reset procedure: a fresh project, then §4.3, the logins and §4.5. Most of the time goes to the load's 35–90 minutes.
6. Tag the demo commit and make a GitHub release that links the demo script and lists known limits.

**Proof:** the guest Cypress specs pass against the hosted URLs, and the demo script runs once end to end on the hosted site.

**Left out:** the ADMIN demo identity.

## Wave 1: safety

### #148 (09) Dependency vulnerabilities · S

**Already there**

- Nothing automated. `npm audit --omit=dev` on 7 December found 1 critical and 5 high vulnerabilities in `next` (16.2.6), `postcss`, `sharp`, `nanoid`, `ws` and `source-map-js`, plus 1 moderate.
- `frontend-ci.yml` runs lint, typecheck and build. The backend has no CVE scan, and neither app has an SBOM.

**Steps**

1. Upgrade `next` to the newest 16.x patch first, since it pulls in most of the others. Fix what's left with targeted upgrades, not blanket `overrides`.
2. Run lint, typecheck, build, `npm test` and the public Cypress specs.
3. Add `npm audit --omit=dev --audit-level=high` to `frontend-ci.yml`.
4. Add a backend dependency scan and CycloneDX SBOMs for both apps. Pin every action by commit SHA, as in 8f07da7.
5. Write the exception rule (CVE, impact, mitigation, owner, expiry date) into [security-and-role-model.md](../reference/security-and-role-model.md).

**Proof:** the audit shows no high or critical vulnerability, and a branch with a known vulnerable version fails CI.

### #153 (14) One active team per player, enforced by the database · S · done in V46

Done on 7 December: V46 resolves duplicates (left-but-active rows, rows in disbanded teams, then one team kept per profile, captaincy first) and adds `team_members_one_active_team_per_profile_idx`. Every path answers 409 `ACTIVE_TEAM_CONFLICT`. `OneActiveTeamIntegrationTest` covers the flows, the database rule and two invitations accepted at once. The local database had no duplicates when V46 ran there.

**Already there**

- Only service checks: "Profile already belongs to another active team" in `TeamJoinRequestService.java:200` and `TeamRosterService.java:597`. 88de05a locks the team row during tournament registration (`findByIdForUpdate`), but nothing serializes joining a team. The database allows two active memberships.
- No profile has two active teams on the hosted demo or the clean reference, but 41 do in the local development database.

**Steps**

1. Migration: first resolve duplicates. Keep the newest active membership, set `is_active = false` and `left_at` on the older ones, and report how many changed. Then add a partial unique index on `team_members(profile_id) where is_active`.
2. Check that creating a team gives the captain an active membership, so the captain falls under the same rule.
3. In invitation accept, join approval, manual add, ownership transfer, leave, remove and disband: deactivate before activating, inside one transaction.
4. Turn the unique violation into a 409 with a stable error code.
5. Integration tests: each flow in sequence, and two invitations accepted at the same moment, where one must get 409. Use latches, not sleeps.

**Proof:** the concurrent test passes on repeated runs, and the migration clears the 41 on a copy of the local database.

### #156 (17) Atomic notification outbox · M · done in V47

Done on 7 December: the writer is `MANDATORY` and errors propagate, V47 adds the event key (unique per recipient and channel) and the claim columns, `NotificationOutboxWorker` claims with `skip locked` and a lease (settings `dotaops.notifications.worker.*`, env `DOTAOPS_NOTIFICATION_WORKER_*`), and email and Discord rows fail for good until #176 adds the providers. `NotificationOutboxIntegrationTest` covers rollback, duplicates, two workers, an expired lease and the retry limit.

**Already there**

- `NotificationOutboxWriter.java:20` writes in its own transaction (`REQUIRES_NEW`). A notification can therefore outlive a rolled-back change, or be lost while the change commits.
- Nothing processes the outbox on its own. Only `AdminNotificationOutboxController` calls the processor.
- The statuses are `queued`, `sent`, `failed` and `cancelled` (V2), plus `processing` and `delivered` (V27). There is no claim with `skip locked` and no lease.

**Steps**

1. Write the outbox row in the caller's transaction (`MANDATORY`), and stop swallowing errors.
2. Migration: a unique event key, lease columns (claim token and lease expiry), the attempt count, the next-attempt time, and a final status for rows given up on.
3. Claim batches with `for update skip locked` and a lease, and finish by claim token: the same pattern as `MatchImportRepository.claimNext`.
4. A `@Scheduled` worker behind an enable flag like `DOTAOPS_IMPORT_WORKER_ENABLED`, with backoff and a retry limit.
5. A dispatch contract per channel. A channel with no working provider must never mark a row delivered (see #176).
6. Tests: commit and rollback together, a duplicate event, two workers, an expired lease, the retry limit.

**Proof:** a domain change that rolls back leaves no outbox row, and two workers never deliver the same row.

### #150 (11) Serialize registration approval · S–M · done

Done on 7 December: the approve, reject and waitlist bodies take an optional `expectedStatus`. When the registration has moved since, the review answers 409 `STALE_STATE` and changes nothing; the organizer page sends the status it shows and reloads the list on that answer. `TournamentRegistrationStatus.canBeReviewedTo` holds the allowed moves: any decided status from any status, never back to pending. The same decision twice still returns the registration unchanged. With #156 the notification commits with the review. `RegistrationReviewConcurrencyIntegrationTest` covers four approvals racing for the last place, the same approval twice, an approve and a reject at once, and a stale review. Writing it found that every review without a seed number failed on Postgres (`seed_number` got a text parameter, since 7295a36); the parameter is now cast to integer.

**Already there**

- Done in 88de05a:
  - Register, check-in and review take the tournament row lock first (`TournamentRepository.lockForUpdate`). Reviews for one tournament run one at a time, so the `max_teams` count is current.
  - Registering also locks the team row (`findByIdForUpdate`).
  - Reviewing to the status a registration already has returns it unchanged and sends no second notification. A repeated check-in does the same.
  - Registering, reviewing and check-in are refused once the tournament status no longer accepts registration changes (`TournamentStatus.acceptsRegistrationChanges`).
- Still open:
  - The request doesn't say which status it expects. A reviewer working from a stale list can still turn an approved registration into a rejected one: it runs after the other review, not alongside it.
  - The notification is still written in its own transaction (#156) and can outlive a rolled-back approval.
  - The tests are unit tests with mocks. No Postgres test runs two reviews at once.
- No tournament on the hosted demo has more approved teams than `max_teams`.

**Steps**

1. Write down which moves a review may make between `pending`, `approved`, `rejected` and `waitlisted`, next to `acceptsRegistrationChanges`.
2. Add the expected status to the review request. A move the table doesn't allow, or one from a status that has since changed, gets 409 and changes nothing.
3. With #156 in place, the notification commits or rolls back with the approval.
4. Postgres tests with latches: several approvals at once for the last free place (exactly one succeeds), the same approval twice, and an approve and a reject at once.

**Proof:** the concurrent tests pass on repeated runs, and approved teams never exceed `max_teams`.

### #151 (12) Serialize match status changes · M · done

Done on 7 December: `MatchAction` holds the table of actions each match status allows (also in `docs/reference/match-lifecycle.md`). Every match action body takes an optional `expectedUpdatedAt`; when the match has changed since, the action answers 409 `STALE_STATE` and changes nothing. The organizer page sends the `updatedAt` it shows and reloads on that answer. The same result sent again is still answered unchanged. `MatchActionConcurrencyIntegrationTest` runs start against cancel, two different results, a reschedule against a result and the same result twice, each several times.

**Already there**

- Done in b3d2353 and 251b9e1:
  - Every match action goes through `MatchManagementService.lockEditableMatch` (`:181`). It takes the tournament row lock, then reads the match again. Changes to matches of one tournament therefore run one at a time, and the check sees the current row.
  - Matches can't change once the tournament is `finished` or `archived`.
  - The same result sent again to a finished match returns it unchanged (`:160`).
  - The linked-game import (`LinkedMatchImportService`) takes the same lock, and a result that contradicts imported game wins is refused.
- Still open:
  - The allowed moves between `scheduled`, `ready`, `live`, `finished` and `cancelled` are spread over `if` checks (`:218-258`), not written down in one table.
  - A correction to a finished match doesn't say which version it saw. Two different corrections sent at once both apply, one after the other, and the second wins.
  - No Postgres test runs two actions at once.
- Advancement runs in the same transaction as the result and writes its own audit log. Matches also have an audit trigger (V2).

**Steps**

1. A transition table in the code and the docs: for each match status, the actions allowed from it.
2. A correction to a finished match sends back the version it saw (for example `updated_at`), and gets 409 when that version is stale.
3. Tests with latches, each run many times: start against cancel, two different results, a reschedule against a result, and the same result twice.

**Proof:** of two conflicting requests, exactly one succeeds, and the other gets 409 and changes nothing.

### #152 (13) Serialize bracket generation and advancement · M · done in V48

Done on 7 December: V48 adds `matches_bracket_position_idx`, unique on tournament, stage, round and position where a position is set; it stops with the duplicates named instead of deleting any (the local database had none). Generation answers 409 if the index catches a second bracket. Advancement writes a slot and the next match only if they still hold the team it read, the slot is unlocked and the match has not started; otherwise 409 `STALE_STATE` rolls the result back. `BracketConcurrencyIntegrationTest` covers two generate requests at once, a regenerate after a match went live, two feeder results at once, the same result twice and the guarded writes.

**Already there**

- Done in b3d2353 and 251b9e1:
  - `TournamentBracketService.generateBracket` (`:80`) takes the tournament lock first. Two generate requests run one at a time, and the second sees the first one's bracket.
  - Generating is refused once the tournament has closed. Regenerating is refused once competition or linked imports have been recorded. Playoffs wait for a finished group stage.
  - Advancement is called only from match actions and bracket generation, which hold the same lock. Advancement into a match that has started or closed is refused.
- Still open:
  - `matches` has no unique rule for tournament, stage, round and position. The lock is the only guard, so a path that forgets it can still create duplicates. `match_slots` is unique per match and slot (V2).
  - Advancement still updates `match_slots` and `matches` by id only (`MatchAdvancementRepository.java:55-77`), whatever the slot holds by then.
  - No Postgres test runs two requests at once.
- A repeated advancement already writes nothing, and locked and manual slots are refused.
- None of the 427 matches on the hosted demo share a position, so a unique index applies cleanly there.

**Steps**

1. Migration: a unique index on `matches(tournament_id, stage_name, round_number, bracket_position)`. Check the local databases for duplicates first, as in #153.
2. Advancement updates a slot only if it still holds the team it read (`team_id is not distinct from ?`). No row means something changed it outside the lock: 409 and a rollback.
3. Tests with latches: two generate requests at once, a regenerate after a match went live (refused, nothing deleted), results of two feeder matches into the same next match, and the same result twice.

**Proof:** two generate requests at once leave one bracket, and every advancement appears once in the advancement audit log.

### #147 (08) Steam session, logout, CSRF and rate limiting · M · done in V49

Done on 7 December: the Steam secret has no fallback, and with an `https` return URL the backend refuses to start without its own secret or with an insecure cookie (`SteamSessionSettingsCheck`). Logout revokes the cookie's `jti` in `private.steam_session_revocations`, and the Next.js logout route now calls the backend. Cookie writes need an `Origin` (or `Referer`) on the CORS allow-list. Rate-limit counters are in `private.rate_limit_counters`, shared by all instances (`DOTAOPS_RATE_LIMIT_STORE=memory` for one instance). `SteamSessionSecurityIntegrationTest` covers the four proofs below; the SameSite choice is in the security model §18.

**Already there**

- The Steam session secret falls back to `SUPABASE_JWT_SECRET` (`application.properties:64`).
- CSRF protection is off (`SecurityConfig.java:47`).
- `POST /api/auth/steam/logout` exists. Since c983d44 the frontend's `signOutCurrentUser` (`lib/auth.ts:245`) signs out of Supabase and calls it through the new Steam proxy route (`app/api/steam/[...parts]/route.ts`). The cookie itself stays valid until it expires.
- Client addresses are taken from proxy headers only for trusted proxies (`ClientIpAddressResolver`, `DOTAOPS_TRUSTED_PROXIES`).
- The rate limiter keeps its counters in memory (`RequestRateLimiter`), so each backend instance counts on its own.

**Steps**

1. Remove the fallback. In production, refuse to start without `STEAM_SESSION_JWT_SECRET`, or with cookies that are not Secure and HttpOnly. Document the SameSite choice.
2. Make logout revoke the session: a session version per profile, or a small table of revoked sessions, that the cookie check compares. Clear the cookie with the same attributes it was set with.
3. For cookie-authenticated mutations, require an `Origin` or `Referer` from the CORS allow-list. Calls with a bearer token are unaffected. The Steam proxy route forwards cookies, so check it too.
4. Move the rate-limit counters to Postgres (one upsert per key and window), keyed by user and IP, with the same 429 body everywhere.

**Proof:** tests show that:

- an old cookie gets 401 after logout;
- a cross-origin POST is refused;
- a spoofed `X-Forwarded-For` is still rate-limited;
- two limiter instances on one database share the count.

### #145 (06) Public privacy and function grants · M

**Already there**

- Done:
  - V40 makes public tournament visibility follow the lifecycle.
  - V41 revokes the analytics views from browser roles.
  - V45 (251b9e1, on `development`) gives browser roles only the published columns of `tournaments`, `tournament_registrations` and `matches`, and new tournaments start private (`is_public` defaults to false).
- Still open:
  - `V1__initial_dotaops_schema.sql:684-687` grant four helper functions to `anon`.
  - V23 grants `anon` columns of `match_games` and `match_players`.
  - `v_group_standings` (V16) and `public_match_import_status` (V1, V20) are granted to `anon`.
  - Security-definer functions appear in 17 migrations, and each needs its `search_path` checked.
  - Postgres grants EXECUTE on every new function to PUBLIC by default.

**Steps**

1. Write the inventory as queries, and keep them in a test so they run on every build. The queries list:
   - security-definer functions without a fixed `search_path`;
   - functions that PUBLIC, `anon` or `authenticated` can execute;
   - tables, views and columns granted to `anon`.
2. Decide each object. Keep it if an RLS policy or the browser needs it, and write down why. Revoke it if nothing needs it. Functions that RLS policies call must stay executable by the roles those policies run for.
3. Migration:
   - revoke EXECUTE on the private and privileged functions;
   - change the default privileges so new functions aren't public;
   - set `search_path` on every security-definer function;
   - limit USAGE on the private schema.
4. Give `anon` minimal projections only: no contact email, metadata, external accounts, notification payloads or manual-player notes. Soft-deleted teams and inactive memberships stay hidden unless the public contract says otherwise. Former players on team pages are public since the 6 December amendment.
5. Extend `DatabasePolicyIntegrationTest` with the refused cases, run as the real roles.

**Proof:** the inventory queries return only documented exceptions.

Done on 7 December: V50 revokes EXECUTE on every private function and the two public trigger functions from PUBLIC, `anon` and `authenticated`, then grants back only the RLS policy helpers: eight to `anon` and `authenticated`, seven more to `authenticated`. `refresh_dotaops_analytics`, `write_audit_log` and the trigger functions are not executable by browser roles. New functions no longer get EXECUTE for PUBLIC (default privileges), browser roles lose USAGE on `private` and TRUNCATE, REFERENCES and TRIGGER on every public table, and `anon` loses the outbox, external accounts, join requests and import events. `anon` reads only the public columns of profiles, teams, manual players, registration members, groups and imports. Every security-definer function already had a fixed `search_path`. The public tournament teams endpoint no longer returns the captain's note on a manual player. Former members of active teams stay public; rows of disbanded teams stay hidden. `DatabasePolicyIntegrationTest` holds the inventory (executable functions, anon tables and hidden columns, unpinned definers, a new function's default grants) and runs the refused reads and calls as the real roles. Left for #149: the same column projections for `authenticated`, which today only the backend uses.

### #149 (10) Security regression tests · M

**Already there**

- `DatabasePolicyIntegrationTest` and `RoleCapabilityPolicyIntegrationTest` exist, and `backend-ci.yml` runs the Postgres integration tests.
- There are no tests for sessions, CSRF, proxies or rate limits.

**Steps**

1. A matrix in [security-and-role-model.md](../reference/security-and-role-model.md): unauthenticated, player and captain against tables, views, functions and endpoints, each allowed or refused.
2. Database tests as the real roles (`set local role` with JWT claims): select, insert, update, delete and execute, and a check that RLS is on for every public table.
3. API tests:
   - direct business writes are refused while the backend equivalents work;
   - captain ownership and status;
   - profile fields;
   - public privacy;
   - import and analytics scope.
4. The session tests from #147.
5. Make the suite a required check on `development` and `main`. That's a GitHub setting.

Done on 7 December, except step 5: the matrix is §20 of the security model, and each row names its test. `SecurityMatrixApiIntegrationTest` runs 33 role and endpoint pairs (unauthenticated, player, captain, two organizers, admin) on a fresh fixture, so an organizer or captain gets the same endpoint on their own object and on someone else's; it also checks that a profile update cannot set the role or Steam identity. `SecurityMatrixDatabaseIntegrationTest` runs as `anon` and `authenticated`: INSERT, UPDATE and DELETE on every table in `public` and `private` are refused with 42501, RLS is on for every public table, private tables are closed, and a player reads only their own notifications, external accounts and invitations. V51 gives `authenticated` the same column limits as `anon` (left over from #145). The session tests are those from #147. Step 5: `main`'s branch protection already requires `Backend test, build and migration smoke` (and `Frontend checks` with a reviewed PR), so a failing security test blocks the release PR. `development` stays unprotected on purpose, because a required check there would also refuse the direct pushes the team works with.

**Proof:** removing one revoke on a test branch fails CI.

**Left out:** organizer cross-tenant cases and admin cases.

## Wave 2: foundations

### #158 (19) Full hero catalog on every database · S–M

**Already there**

- A manual sync (`HeroSyncService`, `HeroSyncController`), and the replay's catalog sync from the raw cache (`CatalogSyncService`).
- `heroes` has the Dota id, the names, the slug and the images, but no active flag, source or last-sync time.
- Nothing fills an empty catalog when the backend starts.
- Since 130b18f a hero sync also links earlier imported players whose hero was missing (`HeroRepository.linkPreviouslyImportedHeroes`), so a late sync repairs old imports.

**Steps**

1. Migration: add `is_active`, `source` and `last_synced_at`.
2. Bootstrap: when the catalog is empty or out of date, sync from the OpenDota constants. Run it at backend start (behind a flag) or as a deploy step, idempotent by `dota_hero_id`.
3. Compare the id sets with the source, and report missing, unknown, duplicate and stale heroes.
4. In the importer, an unknown hero id writes a diagnostic import event and keeps the id, as the catalog rule in AGENTS.md says.
5. Find and remove the capped hero lookup the issue mentions. This pass didn't locate it.
6. Keep the manual resync and add it to the release checklist.

**Proof:** an empty database gets the full catalog without hand-written SQL, and a second run changes nothing.

Done on 7 December. V52 adds `is_active`, `source` (`opendota` or `opendota_cache`) and `last_synced_at` to `heroes`. A sync validates the whole list first and runs as one transaction. It updates a hero only when a field changed, deactivates heroes the source no longer lists (they stay for old games but leave the lookup), and reports inserted, updated, unchanged, deactivated and duplicate ids. An empty or invalid list changes nothing. `HeroCatalogBootstrap` syncs from OpenDota after startup when the catalog is empty or older than `DOTAOPS_HERO_BOOTSTRAP_MAX_AGE` (7 days); `DOTAOPS_HERO_BOOTSTRAP_ENABLED=false` turns it off, and tests and the replay keep it off. A failure only logs a warning. An import whose players have unknown hero ids writes an import event naming them; the ids are kept and the next sync links them. The capped lookup was `GET /api/lookups/heroes` (10 by default, at most 100 of 127 heroes): it now returns every active hero. The manual resync stays at `POST /api/admin/heroes/sync` and is in the hosted-demo checklist. Proof: against an empty Postgres 16, the first backend start inserted all 127 heroes from OpenDota and the second saw a fresh catalog and changed nothing. `HeroCatalogIntegrationTest` covers the first fill, a resync, a change, a dropped and returning hero, duplicates, a bad or empty list and a late link.

### #155 (16) Audit actor and coverage · M

**Already there**

- `DatabaseActorContext` sets the actor with `set_config(…, true)`. That lasts only for the transaction, so it can't leak to the next request on a pooled connection.
- The V11 trigger falls back to `auth.uid()`. Audit triggers come from V2, V31, V32 and V44 (`tournament_staff`, b3d2353), and the replay has its own bot actor.

**Steps**

1. List every mutation endpoint, background job and trigger, and which tables are audited.
2. Add the role, the origin and the correlation id (from #184) to the actor context. Give the import worker, the outbox worker and the hero sync a named system actor.
3. Add audit triggers for:
   - invitations and join requests;
   - registrations;
   - groups and slots;
   - matches and games;
   - imports and heroes;
   - the notification lifecycle.
4. An allowlist for what goes into the JSON snapshots, and no update or delete on `audit_log` for any app role.
5. Tests:
   - each request records the right actor;
   - a rollback leaves no audit row;
   - background work records the system actor;
   - redaction works;
   - two requests on one pooled connection keep their own actors.

**Left out:** the `/admin/audit` page.

Done on 7 December; details in [audit-log.md](../reference/audit-log.md). `AuditingTransactionManager` sets the actor at the start of every transaction: the signed-in user for a request, or a named system actor for the import worker, the outbox worker, the hero bootstrap and the replay. The values are transaction-local. `CorrelationIdFilter` gives every request an id (`X-Request-Id`). V53 adds the role, origin, job label and request id to `audit_log`. It audits invitations, join requests, manual players, registration members, groups and group teams, slots and heroes, and the outbox and import lifecycles (claims and leases are left out). It redacts tokens, emails, metadata and raw payloads, and makes the log append-only for every role, with an explicit maintenance switch for a deliberate cleanup. Writes that used to autocommit without an actor (outbox claims and read markers, avatar and profile sync) now run in transactions. The correlation id is generated here; #184 can reuse it. `AuditIntegrationTest` covers player, organizer, admin and worker actors, rollback, redaction, coverage, pooled-connection isolation and append-only.

### #154 (15) One canonical tournament and match API, public side · M

**Already there**

- 32 controllers with about 170 route mappings, including three tournament route families: `/api/public/tournaments`, `/api/tournaments/…` and `/api/organizer/tournaments/…`.
- Dead frontend calls with no callers: `getMatches` (`/matches`, `lib/data.ts:100`) and `getRoadmap` (`/roadmap`, `lib/data.ts:133`).
- Four frontend tournament data modules: `tournament-data`, `tournament-match-data`, `tournament-bracket-data` and `tournament-group-data`.

**Steps**

1. Generate an inventory into `docs/api/`. For each route: the method, the DTO, the consumer, and whether it is active, legacy, duplicated or missing.
2. Choose the canonical public and player routes for tournaments, groups, brackets, schedules, matches and games. Each gets its DTO, status meaning, pagination and error shape.
3. Delete `getMatches`, `getRoadmap`, and `components/priority-roadmap.tsx` if nothing else uses it. Merge the frontend tournament and match modules into one.
4. Decide the public path for a match (series). #173 and #177 build on it.
5. Mark duplicates deprecated with a removal date, and add controller contract tests.

**Left out:** merging the organizer routes.

Done on 7 December; the contract is in [api/tournament-match-api.md](../api/tournament-match-api.md).

- **Canonical public routes:** the `/api/public/tournaments` family. The detail now also takes a slug, and the list and detail gained the fields the frontend read from the old routes: check-in window, registrations, settings and image.
- **Public match path:** `/api/public/matches/{matchId}`, with its games at `/api/public/games?seriesId=`.
- **Old public routes:** they keep their response shapes and are marked with `Deprecation`, `Sunset` (1 February 2027) and a successor `Link`.
- **Removed:**
  - the group write aliases outside `/organizer`;
  - the dead `getMatches` and `getRoadmap` with `lib/data.ts`, `lib/mock-data.ts` and `priority-roadmap.tsx`;
  - the duplicate organizer writes in `tournament-data.ts`.
- **One visibility rule:** every public tournament query uses `PublicTournamentVisibility`.
- **Frontend modules:** the four tournament modules stay separate, one per concern. Each calls only canonical routes, so merging them would only move code.

### #182 (43) OpenAPI · M

**Already there:** no generator in `backend/pom.xml`. The folder `docs/api/` exists.

**Steps**

1. Add springdoc-openapi. It's a new dependency, so it needs your OK. Group the routes as public, me, organizer and admin.
2. Generate the document in CI, commit it as `docs/api/openapi.json`, and lint it.
3. Contract tests for the key endpoints, and a CI failure when the committed document and the running backend differ.
4. Document the error format and the auth examples.

Done on 8 December; how it works is in [api/README.md](../api/README.md#openapi).

- **Library:** springdoc-openapi 3.0.3, API only with no Swagger UI. It is the line built on Spring Boot 4.0.
- **Document:** `docs/api/openapi.json`, OpenAPI 3.1, 164 operations.
  - Each operation has one area tag: public, auth, me, player, organizer or admin. The plan's four areas gained `auth` and `player`, for the signed-in routes outside `/api/me`.
  - Its access and roles are read from the real security rules.
  - Shared error responses come with examples, and the routes deprecated in #154 are marked.
- **`OpenApiDocumentTest`** runs in the unit job:
  - it fails on drift, on an invalid document (operation ids, tags, path variables, `$ref`s, canonical and deprecated routes), or when the documented access differs from real requests (401 for anonymous callers, 403 for a player);
  - CI uploads the generated document as an artifact.
- **Lint:** done by that test, not by a separate linter, so no new CI tool.

### #161 (22) Analytics filters, URL and scope · M

Done on 8 December: the hero in the URL is now `selectedHeroId`, a selection only (the old `heroId` link still reads), and the frontend never sends a hero data filter. `analytics-url-state.ts` gained `recheckFilters` and `recheckSelectedHero`, so a team, tournament or hero that the loaded lists don't offer is dropped. A malformed or missing parameter is 400 `VALIDATION_FAILED` naming the field on every route, and `AnalyticsFilterContractTest` checks 400 and 403 without data on 14 analytics routes. The contract is in [backend-analytics-api.md](../reference/backend-analytics-api.md) ("Pogodba filtrov"). The Cypress reload test was written but not run, since it needs the full stack.

**Already there**

- Personal analytics refuse another profile's id (`AnalyticsScope.java:49`, `PersonalAnalyticsService.java:188`).
- `selectedHeroId` and `heroFilterId` exist in the player analytics components.

**Steps**

1. One typed filter contract, shared by the frontend type and `AnalyticsScopeRequest`. Write its names, types, allowed combinations and defaults into [backend-analytics-api.md](../reference/backend-analytics-api.md).
2. One module that writes and reads the URL, with round-trip unit tests.
3. Changing a parent filter (season or tournament) resets or rechecks the team, player and hero picks below it.
4. Invalid parameters get the same 400 everywhere. A scope you may not see gets 403 with no partial data, for team, tournament, public and compare.
5. Tests: backend 400 and 403, the frontend round trip, and a Cypress reload that keeps the filters.

**Left out:** the organizer scope, since organizers get no analytics (35f5ac9).

### #168 (29) Query budget and N+1 · M

Done on 8 December. `QueryBudgetIntegrationTest` counts each request's statements with datasource-proxy (a test-only dependency) against the budgets in `backend/src/test/resources/query-budget.json` (41 endpoints). Each endpoint must run the same number of statements at scale 8 and at scale 80, and the public tournament list does: 3 at both. Fixes:
- tournament analytics read the picked heroes in one query, not one per tournament (10/12 statements, up to 102 at `limit=100`, now 3);
- the public team page no longer grows with the square of the team's games (134 ms to 22 ms of database time at 318 games);
- the tournament page reads groups and the schedule from the detail instead of fetching them again.

A load test of 32 concurrent clients on a 10-connection pool had no failures. No cache was needed. Method, measurements and plans: [query-budget.md](../reference/query-budget.md).

**Already there:** no query counting. `tools/replay/latency.py` measures response times.

**Steps**

1. Count SQL statements per request in tests, with datasource-proxy as a test-only dependency or a small JDBC wrapper.
2. A versioned budget file per endpoint, and a test that fails when an endpoint goes over.
3. Rewrite the public tournament list and the other list aggregates as set-based SQL. Cut duplicate frontend requests where a page fetches the same snapshot twice.
4. Run `EXPLAIN (ANALYZE, BUFFERS)` before and after every index change.
5. Add a cache or materialized view only where a measurement shows the need, with freshness and invalidation written down.

**Proof:** the tournament list runs the same number of statements for 8 tournaments as for 80.

## Wave 3: player and public features

### #180 (41) One safe upload pipeline · M

Done on 8 December. Avatar, team logo and team banner share one lifecycle: an upload URL for a new path per upload (`<name>-<uuid>.<ext>`, no upsert), the upload, then a confirm that checks the stored object (owner's path, exists, recent, size, stored content type, magic bytes) before the row references it, and deletes it when it fails. `StorageCleanupJob` deletes objects older than 24 hours that no profile or team references by path or URL. V55 widens the path constraints and drops the client write and read policies and their helpers (V32, V34): only the backend writes, public URLs still work. The multipart endpoints are gone; the frontend uses `lib/signed-upload.ts` for all three, and team settings gained banner upload. The admin may manage team images, as with the team's other edits. Details: [backend-storage-upload-api.md](../reference/backend-storage-upload-api.md).

**Already there**

- Signed upload (an upload URL, then a confirm) for avatar, team logo and banner.
- The frontend still uses the old multipart uploads for the avatar (`lib/auth.ts:212`) and the team logo (`lib/team-data.ts:740`). It never uploads a banner.
- The backend still has the multipart endpoints: `/me/avatar` (`ProfileController`), and team logo and banner (`TeamController.java:77` and `:85`).

**Steps**

1. One place for the buckets, paths, size limits, MIME types and extensions of each image kind.
2. Confirm checks that the object exists, that the path belongs to the caller or their team, and that size, content type and magic bytes are right. The alternative is to re-encode the image.
3. Refuse outside URLs and other owners' paths.
4. Move the avatar and logo uploads in the frontend to the signed flow, and add the banner.
5. A cleanup job for unconfirmed uploads that never deletes an object still in use.
6. Remove the multipart endpoints once nothing calls them.
7. Tests for allowed and refused confirms, and for the storage policies (V32, V34).

**Left out:** the tournament photo, which is an organizer feature. It can move to the same pipeline later.

### #178 (39) Team management UI · M–L · done

Done on 8 December, with the agreed scope: manual players get add, inline edit and remove with a confirmation on My Team (`team-manual-players.tsx`, checks in `lib/team-manual-players.ts`). The team edit form, logo and banner (#180), roles, kick, invitations, join requests, transfer, disband and leave were already there; the member panel shows real numbers. The confirmations for declining a join request and cancelling an invitation were left out. `TeamRosterApiIntegrationTest` shows a member is refused every captain operation with 403 and changes nothing. `team-management.cy.ts` covers the captain (settings, images, the manual player flow when the roster has room; the seeded roster is full) and a member who sees no captain controls and no image upload. The test found that a PATCH with `null` did not clear a field (Jackson 3 picked the many-argument constructor); `@JsonCreator` on the empty constructor of the team, manual player, profile and tournament PATCH bodies fixes it, with `PatchRequestNullBindingTest`.

**Already there:** the backend has every team operation: edit, members, manual players, invitations, join requests, transfer, disband, leave, logo and banner. In the frontend, manual players are only read. Logo and banner upload use the signed pipeline since #180.

**Steps**

1. An edit form for the fields a captain may change.
2. Create, edit and delete for manual players.
3. Logo and banner through #180.
4. One roster panel for invitations, join requests, roles, remove, leave, transfer and disband, with confirm dialogs and protection against double submits.
5. Show the backend's validation and permission errors as they come.
6. Replace the made-up statistics the issue mentions, such as the win rate, with real data or "unavailable".
7. Cypress: the captain flow, and a member who is refused.

### #173 (34) Match (series) analytics · M · done

Done on 8 December: `GET /api/public/matches/{matchId}/analytics` (`docs/reference/public-analytics-api.md` section 21) returns the series as the tournament records it, coverage ("2 of 4 games imported", with pending, failed and not imported games), each game with its state, sides, winner, duration and heroes, and team and player totals over the imported games only. Advanced values come only from parsed games and are `null` without them; unlinked players stay together without their account id. Three statements per request (query budget 4 with the rate limit). The page `/stats/series/{matchId}` shows it with a reusable `SeriesPanel` for 38, and each game page links to its series. `PublicSeriesAnalyticsIntegrationTest` covers best of 3, a partial best of 5 (pending, failed and cancelled games, a missing player row, a standalone game left out), a single game, an empty series, an unlinked player and private, draft and unknown series (404); `public-series.test.ts` covers the parser and texts. Checked in the browser on a real BLAST series.

**Already there:** a page for each game, with draft, objectives, gold and XP curves and the win probability line (public analytics phases 1–5), and the null rules for unparsed games (V39, V42). Nothing shows a best-of series as a whole.

**Steps**

1. A series contract: summary, games, score, durations, teams, picks, and team and player totals.
2. Tie every metric to the match and its games, and leave standalone games out.
3. A partial or failed import shows how many games are in, for example "2 of 3 games imported". A missing metric is "unavailable", never 0.
4. A reusable series panel for the page in #177.
5. Tests: one game, best of 3 and best of 5, a partial import, an empty series, and a tournament that isn't public (404).

**Left out:** the organizer and admin view.

### #177 (38) Public team, player and match pages · M · done

Done on 8 December. The tournament page links team names in the schedule, standings, bracket and the new Teams tab to the team pages, each match row and bracket card to the series page from #173 (`/stats/series/{matchId}`), and roster players to their player pages. The Teams tab lists each approved team's roster snapshot (`tournament_registration_members`, starters, then the bench; players without an account as text), from the same detail request (one more statement, budget 13). A team with an approved registration in a public tournament and a player on such a roster now have a page before their first imported game, with an empty-stats state and a Tournaments section (`tournaments` in sections 15, 17 and 18 of `docs/reference/public-analytics-api.md`). A disbanded team answers 404 and has a `null` slug in every public answer, so it shows as plain text. The privacy pass found nothing else to remove: the roster returns only the profile id, public name, role and starter flag (no email, Steam id or captain's note), the series shows import state but no error text, and `settings` holds only format rules. `PublicPagesIntegrationTest` covers rosters without private fields, pages before the first game, pending, private and draft registrations (404) and the disbanded team; `public-tournament-pages.cy.ts` opens the team, player and series pages from a tournament and checks a phone's width.

**Already there**

- Public pages for teams, players and single games (`/stats/teams/[slug]`, `/stats/players/[profileId]`, `/stats/matches/[dotaMatchId]`), each with a not-found page.
- The tournament page (`components/tournaments/tournament-detail.tsx`) links only to `/stats?tournamentId=…` and `/ekipe`.
- There is no series page.

**Steps**

1. A public series page on the path from #154, built on the panel from #173, listing its games.
2. Links to the team, player, series and game pages from the tournament page, standings, bracket, schedule and rosters.
3. Check every public DTO for contact data, external accounts, notes and import diagnostics. A soft-deleted team answers not-found.
4. Loading, error, metadata and mobile states on the new page.
5. Tests: extend the public Cypress specs, and add API tests that private fields never appear.

### #171 (32) Tournament analytics · M · done

Done on 8 December, public only (the organizer view already exists): `GET /api/public/tournaments/{id}/analytics` (`docs/reference/public-analytics-api.md` section 22) returns series by status, coverage (played, imported, parsed, with a draft, pending, failed and not imported games, and a `partial` flag), the sample's durations with the shortest and longest game, kills and side balance, team records (series and game W–L from every played game, durations from the imported ones), hero meta (picks, wins, bans, pick, ban and contest rates; bans only over games with a draft) and a split per stage and group. Filters for stage or group, team, time and hero; the options come from the whole tournament. The visibility rule is the public tournament list's. Five statements whatever the filters (budget 6 with the rate limit). The tournament page has an Analytics tab with the filters, the coverage note and the tables. `PublicTournamentAnalyticsIntegrationTest` covers the whole tournament (other tournaments and standalone games left out), the filters, a private tournament (404) and an empty one; `public-tournament-analytics.test.ts` covers the query, the stage select, the texts and the parser; `public-tournament-analytics.cy.ts` covers the coverage note, a team filter, a backwards range and a phone's width.


**Already there:** `GET /api/public/analytics/tournaments/{id}`, which the tournament page uses, and a `tournamentId` filter on `/stats`.

**Steps**

1. Extend the contract with match completion, side balance, hero meta, durations, and splits by stage or group.
2. Filters for stage or group, team, time and hero.
3. Show the sample, the import coverage, and a warning when data is partial.
4. The same visibility rules as the public tournament list (V40).
5. Stay inside the query budget from #168, and test the filters in the backend and the frontend.

**Left out:** the organizer and admin scope.

### #166 (27) Hero analytics V2 · M · done

Done on 8 December: `GET /api/me/analytics/heroes/v2` ([hero-analytics-v2.md](../reference/hero-analytics-v2.md)) returns in one answer the hero table (games, W–L, share of the player's games, win rate, KDA, GPM, XPM, hero damage), the player's baseline over every hero, the unknown hero references by Dota id, and for `selectedHeroId` the detail: 14 metrics against the baseline, recent form (5 against the 5 before, the newest 20 games) and the mastery verdict. Every metric carries its games, coverage, time window and whether the sample is enough (5). It reads the snapshot's population, so standalone imports count and a missing value stays `null`. `heroFilterId` (or `heroId`) filters the data, `selectedHeroId` only picks the detail and never changes the table, the coverage or the baseline. A hero without games is an empty detail without a verdict, a hero that is not current is marked, an id the catalog doesn't know is `UNKNOWN`. Three statements, four when the selected hero has no games (catalog lookup). The Heroes tab uses it: the table with sample and "too few" marks, an "Open a hero" picker over the whole catalog, the detail with the verdict, the comparison, form strip, windows and trend lines, and recent games; a selected hero is no longer cleared when it has no games. The V1 hero mastery components are gone; the V1 routes stay. `HeroAnalyticsServiceTest`, `HeroAnalyticsIntegrationTest`, `hero-analytics.test.ts` and three new Cypress tests in `player-personal-analytics.cy.ts` cover it. Checked in the browser on local data (table, a played hero, a never-played hero from the picker: one table request, one detail request per pick). The Cypress spec needs the seeded demo player and was not run here.

**Already there:** public hero pages (`/stats/heroes/[slug]`) and personal hero mastery (`/api/me/analytics/heroes/{heroId}/mastery`). Both hero ids exist in the UI.

**Steps**

1. One V2 response for summary, usage, win rate, KDA, GPM, XPM, damage, recent form and mastery.
2. Every metric carries its game count, time window, coverage, and whether the sample is enough. Reuse the benchmark rules from #165 if they fit.
3. Compare the hero with the player's own baseline without changing the global filter.
4. `selectedHeroId` picks the detail and `heroFilterId` filters the data, as settled in #161.
5. Use the full catalog (#158), and handle unknown, inactive and never-played heroes.
6. Update the hero table, detail and trend. Test both parameters, recent form, the baseline and the empty states.

### #176 (37) Email and Discord delivery · L · done

Done on 8 December; details in [notifications.md](../reference/notifications.md). Each event also queues an `email` row (the recipient's auth user has an address) and a `discord` row (the recipient linked a Discord account) when the channel is on; the address and the Discord id are read when sending and never stored in the row. Email goes through Resend's HTTP API with the row's id as `Idempotency-Key`; Discord is a direct message from the bot, an embed with the row's id as `nonce` and `enforce_nonce`. Rate limits, 5xx, timeouts and a rejected key are retried, a rate limit not before the provider's wait; a recipient who cannot be reached and any other 4xx end the row; a channel that is off never marks a row delivered. `last_error` and the log hold only sentences the code writes. A run stops sending after three quarters of its lease and puts the rest back without counting an attempt. Users link Discord under `/api/me/discord` and on the profile page (OAuth with `identify` and `guilds.join`, the user is added to the DotaOps server, no user token is kept). `POST /api/admin/notifications/test`, Send test on an admin's profile page, queues a test notification for that admin on every channel. `NotificationDeliveryIntegrationTest` and `DiscordLinkIntegrationTest` run in the CI's Postgres job against fakes of both providers (JDK `HttpServer`).

Two things differ from the steps below. There is no migration: the OAuth state is signed (HMAC, bound to the profile, 10 minutes) and not stored. The startup check reports a switch that is on without its keys but does not call the providers, so a wrong key shows up as retried rows with "rejected the API key" or "rejected the bot token". No test calls the real Resend or Discord. The send with the real keys (notifications.md, "First check with real keys") was made on DotaOps-demo at 11:25 UTC on 8 December: the test notification was delivered by email and Discord, and the issue is closed.

**Already there:** since #156 the email and Discord providers fail every row for good (`NotificationDeliveryException.notConfigured`), so no row is marked delivered with nothing sent. Nothing queues email or Discord rows yet: `NotificationOutboxService` writes only `in_app`. `profile_external_accounts` already allows the provider `discord`.

**Decided on 8 December:** Discord notifications are direct messages from a DotaOps bot to users who linked their Discord account, not posts through a channel webhook. One outbox row is one message to one person: both captains of a match get their own, nothing from a private tournament reaches a shared channel, and linking is the opt-in. It also reaches Steam-only profiles, which have no email.

**Steps**

1. Fan-out: `NotificationOutboxService` also queues `email` and `discord` rows for each event, only when the channel is on and the recipient can be reached (an auth user with an email; a linked Discord account). Look up the address or Discord id when sending, never put it in `payload`: users read the payload, and the audit log copies the row.
2. Email through Resend's HTTP API with `RestClient`, not SMTP: Render's free plan blocks the SMTP ports 25, 465 and 587. The notification id is the request's `Idempotency-Key`. Until a domain is verified, the sender is Resend's test address `onboarding@resend.dev`, which delivers only to the Resend account's own address.
3. Discord linking, built like the Steam link flow: a start endpoint with a state value (a migration for the link state, at the next free number), Discord OAuth with the scopes `identify` and `guilds.join`, and a callback that reads `/users/@me`, adds the user to the DotaOps server and saves the Discord id in `profile_external_accounts`. Keep no user access token. An unlink endpoint, and Connect and Disconnect on the profile page.
4. Discord provider: open the DM channel (`POST /users/@me/channels`), then post an embed with `allowed_mentions: {parse: []}`, and the notification id (22 characters in base64url) as `nonce` with `enforce_nonce`, so a resend within a few minutes returns the first message instead of a second one.
5. Templates for registration submitted, approval or rejection, and match scheduled: email subject with a text and HTML body, and a Discord embed, with links from a new frontend base URL setting. Escape user text such as team names: HTML in the email, CR/LF in the subject, markdown and mentions in Discord.
6. Errors. Discord 50007 (DMs closed or the bot blocked), 50278 (no mutual server), 10013 (unknown user) and other 4xx end the row; 429 and 40003 (opening DMs too fast) retry after Discord's `retry_after`, so the exception carries a retry time and the processor uses it; 5xx and timeouts retry with backoff. Mail API 4xx other than 429 end the row; 5xx and timeouts retry. A bad API key or bot token is caught at startup, as `SteamSessionSettingsCheck` does, instead of failing the queue row by row.
7. Processor: provider timeouts and the batch size keep a batch inside the claim lease, so another backend on the same database cannot reclaim a row mid-batch and send it again.
8. Redaction: providers throw only messages we write. No recipient address, API key, bot token, OAuth secret or provider response in `last_error` or the logs.
9. Settings per channel from the environment (`RESEND_API_KEY`, `DOTAOPS_NOTIFICATION_EMAIL_*`, `DISCORD_*`, `DOTAOPS_NOTIFICATION_DISCORD_ENABLED`; the names are already in `.env.example`, and the OAuth redirect URL joins them with the callback): enabled, API key or bot token, OAuth client, server id, sender, timeouts. Document them in [hosted-demo.md](../how-to/hosted-demo.md).
10. Tests: unit tests for the error classes, and `*IntegrationTest` classes with a fake mail API and a fake Discord API (JDK `HttpServer`, no new dependency) for delivery, retry, the final failure, the nonce and the link flow, so the CI's Postgres job runs them.

**Proof:** a test notification arrives by email and as a Discord direct message; a disabled or misconfigured channel never marks a row delivered; a retry after an unknown outcome sends no second Discord message within the nonce window.

**Limits:** exactly-once delivery is not possible. If the provider accepts a message and the database write then fails, a resend after Discord's nonce window, or after Resend's idempotency key has expired, is a second message. With the test sender, email reaches only the Resend account's own address; other users need a verified domain. A user who leaves the DotaOps server or closes DMs from server members cannot be reached; those rows fail for good. Discord's docs ask that DMs be started by a user action and limit bots that open many quickly: linking is that action, and the volume is small. When the bot is set up, check once that it can send without having connected to the Gateway.

**Needs from you:** a Resend account and a sending-only API key in `RESEND_API_KEY` (decided on 8 December: the test sender, no domain of our own); a Discord application with a bot and an OAuth client, and a DotaOps Discord server with the bot in it (the bot needs the Create Invite permission).

### #175 (36) Notification inbox, player half · S–M · done

Done on 8 December; details in [notifications.md](../reference/notifications.md). `GET /api/me/notifications/inbox` returns one page of the caller's in-app notifications, newest first, with the project's `PageMeta` and the unread count of all pages, read in one snapshot; `GET /api/me/notifications/unread-count` feeds the header. Inbox items carry the title, message, read marker and a target (tournament id and slug, match id) read from the payload, never the payload itself (security model §11.2). The header has a bell with the unread count beside the profile, read on mount, on navigation and on tab focus at most every 30 seconds, without polling; `/obvestila` lists 20 a page with Previous and Next, loading, empty and error states, Mark read and Mark all read, and links to the tournament or the organizer's registrations. `NotificationInboxIntegrationTest` covers own-only rows, paging, the unread count after read and read-all, a foreign id (404, left unread) and the email rows left out; Cypress `player-notifications.cy.ts` covers the badge, paging, read markers across a reload and the empty and error states (it needs the seeded demo player, so it was not run locally). No migration: the existing indexes on the recipient serve both queries. The admin half stays open.

**Already there:** `GET /api/me/notifications`, `POST /api/me/notifications/{id}/read` and `POST /api/me/notifications/read-all`. The UI has no inbox; notifications appear only in `lib/mock-data.ts`.

**Steps**

1. An unread count in the header, and an inbox with paging and loading, empty and error states.
2. Read and read-all that stay correct after a reload.
3. Tests that users only ever see their own notifications, and a Cypress flow.

**Left out:** the admin half: outbox diagnostics and requeue.

### #174 (35) Insight feed with confidence · M–L · done

Done on 8 December: [insights.md](../reference/insights.md). Eight versioned rules (`insights-v1`): personal recent form and hero against the rest, team recent form and long against short games, tournament side balance and hero win rates, series economy gap and player standout. Each insight carries its rule and version, scope, time window, metric, value, baseline, difference, sample, coverage and confidence. The method `confidence-v1` (in the metric dictionary) gates on the sample, a coverage of 0.6 and a Bonferroni-corrected z, then scores sample × completeness × stability into `HIGH` or `MEDIUM`; the rest is listed as held back with its reason, without values. Four routes use the access code of the analytics they come from: `/api/me/analytics/insights/v2` (own games, standalone ones only without a team or tournament filter), `/api/teams/{teamId}/insights` (Team Analytics rules), and the public `/api/public/tournaments/{id}/insights` and `/api/public/matches/{id}/insights` (`404` for a tournament that is not public). The frontend shows the feed on a new Insights tab of `/analitika`, above Team Analytics, on the tournament Analytics tab and on the series page, each card with its evidence, "How sure is this?" and a link to the numbers. Tests cover the thresholds and gates, missing data, each rule's signals, access and non-causal wording (`InsightFixtures.CAUSAL`); the one causal V1 sentence ("You perform better with …") was reworded.

**Already there:** `GET /api/me/analytics/insights` returns rule-based player insights (`PlayerInsightResponse`). Each has a title, metric, current and comparison value, sample size and evidence. They have no confidence, coverage, time window or rule version, and exist only for players.

**Steps**

1. Versioned rules: personal first, then team, tournament and match.
2. Add the scope, time window, baseline, coverage, confidence and rule version to every insight.
3. Write the confidence method (sample size, completeness, stability) into [analytics-metric-dictionary.md](../reference/analytics-metric-dictionary.md). Drop insights below the threshold, or mark them as not enough data.
4. Wording that never claims a cause, checked in tests.
5. The same access rules as the analytics each insight comes from.
6. A feed in the frontend that shows confidence and evidence and links to the analytics view.

### #181 (42) UX, accessibility, no fake values · M–L

**Already there**

- Fake or stale content: "Latency: 24ms" on the login form and `lib/mock-data.ts`. Also check `components/telemetry-card.tsx` and `components/priority-roadmap.tsx`.
- No app-wide `error.tsx`, `not-found.tsx` or `global-error.tsx`. Only some stats and tournament routes have their own.

**Steps**

1. Find every made-up value with a code search and one click-through. Replace each with real data or an "unavailable" state.
2. Features outside 1.0 disappear or lose their fake controls.
3. App-wide error and not-found pages, plus route-level ones for the main routes.
4. Shared loading, empty, retry, success and validation pieces.
5. Dialogs trap focus, close on Escape and give focus back.
6. Keyboard, ARIA and contrast checks with axe in Cypress (a new dev dependency), one manual pass, and the agreed mobile widths.
7. One language per page. Remove dead components without breaking the build.

## Wave 4: quality and operations

### #28 (45) Frontend tests in CI · M–L

**Already there:** unit tests run with `node --test` (`src/**/*.test.ts`) but not in CI. There are 13 Cypress specs (public, player, team, organizer). `frontend-ci.yml` runs only lint, typecheck and build.

**Steps**

1. Run `npm test` in CI now.
2. Choose a component-test tool: Cypress component testing (already installed), or Vitest with Testing Library (new dependencies).
3. Mock the API with `cy.intercept` fixtures for success, empty, validation, permission and server-error cases.
4. On every pull request, run the public and player Cypress flows on fixtures. Run the full flows against the local Supabase stack with the replay data nightly or by hand. Keep screenshots and videos as artifacts.
5. Coverage thresholds for the critical modules: the API clients and the analytics filters.

**Left out:** new organizer and admin specs. The existing organizer specs keep running.

### #183 (44) Backend concurrency and recovery tests · M–L

**Already there:** 121 backend test classes, 28 of them Postgres integration tests that run in CI. None of them runs requests in parallel; the backend tests use no latches, barriers or thread pools.

**Steps**

1. Gather the parallel tests from #150–#153 and #156 into one suite, and run each many times in CI to catch flaky ones.
2. Import tests: lease expiry, a crashed worker, retry, scope and match linkage.
3. Outbox tests: commit and rollback, idempotency, retry, giving up, the lease.
4. Audit actor tests (#155), and storage ownership, content and policy tests (#180).
5. The final RLS denial tests, together with #149.
6. One clean Flyway run for the whole suite (`MigrationIntegrationTest`), and no waiting with sleeps.

Done on 8 December; details in [backend-reliability-tests.md](../evidence/backend-reliability-tests.md). Most of it was already in place from #149–#156 and #180: the role matrix, the RLS denial tests, the four race suites, the outbox and import lease tests and the audit actor tests. `WorkerRecoveryIntegrationTest` adds the real import and outbox workers surviving a worker that dies after its claim, a worker that throws inside the job and an import that keeps crashing its worker until the attempt cap (it fails with `PROCESSING_ABANDONED`). It also follows a committed and a rolled-back change to the recipient's inbox and checks the import worker's audit actor. The API matrix now covers reading and retrying a match import for every role. CI now bootstraps a minimal Supabase Storage, so the storage migrations run and a test shows a browser session can neither upload, list nor delete objects; that test used to return early in CI. `MigrationIntegrationTest` also runs Flyway validation and checks that nothing is pending. `TestSuiteHygieneTest` rejects sleeps, disabled tests, assumptions and database tests that are not named `*IntegrationTest`. A CI step fails when an integration test was skipped or a class has no report, and the race and recovery classes run five more rounds. The job is a required check on `main`. The new tests found no bug in the application.

### #184 (46) Observability · M

**Already there:** Actuator with liveness and readiness groups, and a static `/api/health` (`HealthController`). There is no metrics registry, no correlation id, and logs are plain text. Spring Boot 4.0.6 has structured logging built in.

**Steps**

1. A correlation id filter that puts `X-Request-Id` into the log context and carries it into the import and notification workers.
2. JSON logs through Spring's built-in structured logging, with tokens, cookies and secrets redacted.
3. Readiness includes the database, and liveness stays light. Point Render's health check at readiness, and make `/api/health` an alias or remove it.
4. Metrics through Micrometer's Prometheus registry (a new dependency):
   - HTTP and the Hikari pool;
   - import queue size and age;
   - the outbox, its retries and the rows given up on;
   - OpenDota calls.
5. Basic frontend error reporting.
6. SLOs in the docs for availability, the latency of the key APIs and job age, each with its source and threshold.
7. Dashboards and alerts, which need a hosted tool.

**Needs from you:** where dashboards and alerts live (for example a free Grafana Cloud account), and where frontend errors go.

Done on 8 December; details in [observability.md](../reference/observability.md). The request id from `CorrelationIdFilter` now follows the work into the import and outbox workers: V56 stores it on `match_imports` and `notification_outbox`, the workers restore it with the row's id in the log context, background jobs get a run id of their own, and `@Async` tasks copy the context. With `DOTAOPS_LOG_FORMAT=ecs`, which the Docker image sets, logs are ECS JSON and every value goes through `LogRedaction`. Liveness holds only the process state, readiness adds the database, and `/api/health` is a readiness alias (503 when not ready). Micrometer's Prometheus registry, the new dependency, serves `/actuator/prometheus` behind a scrape token: HTTP with SLO buckets, the Hikari pool, outbound calls by host and route template, and queue gauges for imports and the outbox (size, age of the oldest due row, stuck rows, recent successes and failures). The frontend sends uncaught errors to `POST /api/client-errors`, which cleans, rate-limits, logs and counts them; nothing goes to a third party. Four SLOs (API availability, API latency, import freshness, notification delivery) each have a definition, a source and alert thresholds. `ops/observability` holds the Prometheus alert rules and a Grafana dashboard. `backend-ci` runs the rules' promtool unit tests, which simulate each failure and expect its alert to fire, and a backend test checks that every metric the rules and the dashboard read is exported. Discord user and channel ids no longer reach the metric tags. Hosted the same day: Render's health check is readiness and it has the scrape token; a free Grafana Cloud stack scrapes the backend every minute (Metrics Endpoint), with the 20 rules imported as Grafana-managed rules, the dashboard and an email contact point whose test arrived. Grafana Cloud names the job `integrations/metrics_endpoint/...` and the backend-down alert read `up{job="dotaops-backend"}`, so it now fires when the backend's own series stop arriving (c8543d0).

### #30 (47) Staging, CD, backup and restore · L

**Already there**

- The demo is one free Supabase project, one Render service and one Vercel project, deployed from `main` once the Git links are connected.
- The backend runs Flyway when it starts.
- Both Docker images run as root with no `HEALTHCHECK`.
- There are no backups, no restore drill and no GitHub Environments.

**Steps**

1. Staging: a second Supabase project (the free plan allows two active ones), a second Render service deployed from `development`, and Vercel previews. The staging backend may sleep (no keep-alive), so the free hours still cover the demo.
2. CD: GitHub Actions builds one image, pushes it to GHCR, and deploys it by digest to staging. After an approval in a GitHub Environment, the same image goes to production, with deployment records.
3. Migrations as their own CD step before the app deploys, with `flyway info` and `validate` first. Flyway is off at app start in production.
4. Runtime: a non-root user, a `HEALTHCHECK`, pinned base images and Secure cookies.
5. Backups: a nightly `pg_dump` from GitHub Actions to private storage, encrypted and kept for a set number of days. Restore it into a scratch project once and keep the evidence.
6. No test or demo seed in production, and a rollback tried on staging.

**Needs from you:** the staging project and service, GHCR, and where backups are stored.

### #32 (48) Docs and diagrams · M

**Already there:** the README (in Slovenian) still describes things that changed, such as the Docker volumes (`README.md:601`). `docs/diagrami/` has four PNGs with no source files. Many topic docs exist.

**Steps**

1. Bring the README up to date: setup, CI, Docker and the real deployment.
2. Diagrams in Mermaid inside Markdown, so the source lives in the repo and GitHub renders it:
   - ER, with the key invariants;
   - the trust boundary for each role and for the backend's database identity;
   - auth sequences for the Supabase session and for Steam login and logout;
   - data lineage from tournament and match through import to analytics;
   - the outbox sequence;
   - the deployment: Vercel, Render, Supabase and the keep-alive.
3. Link the OpenAPI document (#182).
4. Runbooks: setup, migrations, deploy, rollback, backup and restore, incidents, secret rotation, hero sync, and import and notification recovery.
5. Decision records for the role model and for live SQL versus materialized views in analytics.
6. A link check in CI.

## Wave 5: releases

### #186 (50) Beta release · L

**Already there:** nothing. Its checklist also needs the organizer and admin flows, so it waits for the set-aside issues as well as waves 1–4.

**Steps**

1. Write the beta scope: who takes part, the support channel, bug reporting and the exit criteria.
2. Make a release candidate from one image (#30). Run the security, migration, restore, end-to-end and performance checklists on staging with monitoring on (#184).
3. Let a small group of real players use it, triage what they find, and write the go/no-go record.

### #187 (51) Production 1.0 · M

**Steps**

1. Confirm the beta exit criteria, then tag the approved image.
2. Take a backup and check it, then deploy in order: migrations, backend, frontend.
3. Check the secrets, redirect URLs, Secure cookies, CORS and the Supabase auth settings.
4. Smoke-test each role, then watch health, SLOs, errors, the pool, imports and notifications.
5. Publish the release notes, known limits, a support contact and the rollback steps. #34 stays open.

### #34 (52) Draft simulation and prediction · L

**Already there:** the model runs in the browser (`frontend/public/models`, `frontend/src/lib/draft-prediction.ts`), with no backend endpoint. Where its training data came from and how it was trained isn't documented.

**Steps**

1. Pick the training data, and record its source, licence and time window.
2. A training script in `tools/` that turns the cache into a versioned model file, never edited by hand, like `tools/replay/win_probability.py`.
3. Split by match and by time, so the same game never lands in both training and validation.
4. Compare it with simple baselines (hero win rates, logistic regression) on accuracy, ROC-AUC, calibration and stability across patches.
5. Map the model to the full hero catalog (#158) and refuse unknown ids.
6. Show the confidence, the model version and the limits in the UI. Inference runs in the browser, so either document why it needs no rate limit, or move it to the backend and rate-limit it there.
7. A model card with drift and retraining rules, and a written decision: production, experimental, or off.

## Set aside: organizer and admin

| Issue | What | Why it's out |
| --- | --- | --- |
| [#160](https://github.com/DotaOps/DotaOps/issues/160) (21) | OpenDota data-quality diagnostics | Diagnostics for organizers and admins. |
| [#172](https://github.com/DotaOps/DotaOps/issues/172) (33) | Organizer Analytics V1 | Organizer, and it conflicts with the decision that organizers get no analytics (35f5ac9). |
| [#179](https://github.com/DotaOps/DotaOps/issues/179) (40) | Operational Admin Console | Admin. |
| [#175](https://github.com/DotaOps/DotaOps/issues/175) (36), admin half | Outbox diagnostics and requeue | Admin. |

#150–#152 are organizer actions too, but they're in wave 1: they can corrupt tournament data, and the issue review of 6 December put them first.

## Decisions for you

- **New dependencies** (AGENTS.md rule 3): springdoc-openapi (#182) and Micrometer's Prometheus registry (#184). #176 needs none: email and Discord go through `RestClient`, and its fakes use the JDK's `HttpServer`. Test-only: datasource-proxy (#168), axe for Cypress (#181), and maybe Vitest with Testing Library (#28).
- **Outside accounts and services:** a Resend account with a sending-only key, and a Discord application with a bot and a DotaOps server (#176); monitoring and alerts (#184); the staging project and service, GHCR and backup storage (#30).
- **CI tools:** a backend CVE scanner (#148), an OpenAPI linter (#182) and a link checker (#32).
- **GitHub settings only you can change:** required checks (#149, #28), and Environments with approvals (#30).

## Notes

- **Migration numbers.** The next free one is V46: Filip's V44 (staff audit) and V45 (private tournament columns) are on `development`. #145, #147, #152, #153, #155, #156 and #158 need migrations. Take numbers in the order the work lands. Flyway runs without `outOfOrder`, so a number is never reused or skipped.
- **The hosted demo.** The backend runs Flyway when it starts; the Render log shows "Successfully validated 43 migrations". So a migration merged to `main` reaches DotaOps-demo on the next deploy. V44 and V45 arrive with the next merge of `development` to `main`. V45 changes what the browser can read, so after that deploy run `-Action Check` and the guest Cypress specs against the hosted site. #153's migration changes nothing there, because no profile on the demo has two active teams, and #152's index fits the demo's 427 matches as they are.
- **Render free hours.** Only one always-on free service fits in the 750 hours a month (hosted-demo §4.5). Anything else on Render's free plan must be allowed to sleep.
