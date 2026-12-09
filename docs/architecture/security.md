# Security overview

What DotaOps protects, from whom, and with what. The overview page for [Authentication](authentication.md) and
[Authorization](authorization.md), which hold the detail.

> **Status:** current · **Verified:** 9 December 2026 against the code, the migrations and the workflows at `f62f3b3`

## In short

- The browser is not trusted. Every rule is checked by the backend, and again by the database.
- Anyone can read public tournament data. Nothing else leaves the backend without a reason tied to the caller.
- Secrets live only in the environment of the backend. The frontend holds one key, and that key is public.

## Who trusts whom

```mermaid
flowchart LR
    subgraph untrusted["Not trusted"]
        browser["Browser and Next.js frontend"]
    end
    subgraph identity["Identity providers"]
        auth["Supabase Auth"]
        steam["Steam OpenID"]
    end
    subgraph trusted["Trusted"]
        api["Spring Boot backend"]
    end
    subgraph data["Data"]
        db[("PostgreSQL<br/>constraints, grants, row policies")]
        files["Supabase Storage"]
    end
    browser -->|"sign in"| auth
    browser -->|"redirect"| steam
    steam -->|"verified answer"| api
    browser -->|"token or signed cookie"| api
    api -->|"checks, then one transaction"| db
    api -->|"signs one upload address"| files
    browser -.->|"upload to that address only"| files
```

- The key that the frontend holds identifies a public client. It grants nothing by itself.
- The database refuses on its own. The browser's database roles can read a few public columns and write nothing.
- The service key and the database password never leave the backend.

## Threats and defenses

| Threat | Defense | Held by |
| --- | --- | --- |
| A user calls a route of another role | Route rules, then a check on the object in the service | `SecurityMatrixApiIntegrationTest` |
| A user reads another user's data by guessing an id | The object check; a hidden thing answers `404` | `RoleCapabilityPolicyIntegrationTest`, `NotificationInboxIntegrationTest` |
| Someone calls the database directly with the public key | Grants and row policies for the browser roles | `SecurityMatrixDatabaseIntegrationTest`, `DatabasePolicyIntegrationTest` |
| A stolen Steam session cookie | `HttpOnly`; signing out revokes the session on the server | `SteamSessionSecurityIntegrationTest` |
| A forged request from another site | A write with the cookie needs an allowed `Origin` | `SteamSessionSecurityIntegrationTest` |
| A weak setting in production | The backend refuses to start without its own session secret and a secure cookie | `SteamSessionSettingsCheckTest` |
| Too many requests | Limits by client address or user, counted in the database | `PublicApiRateLimitTest` |
| A faked client address | Forwarded headers count only from a trusted proxy | `ClientIpAddressResolverTest` |
| A harmful or oversized upload | A signed address for one path; size, type and first bytes are checked before use | `StorageUploadServiceTest` |
| A change nobody can trace | An append-only audit log, written by a database trigger | `AuditIntegrationTest` |
| A secret in a log or in the audit log | Redaction of both | `LogRedactionTest`, `AuditIntegrationTest` |
| A draft tournament that leaks | One visibility rule for every public query | [Public statistics scope](../decisions/0008-public-statistics-scope.md) |

## Personal data

| Data | Who can read it |
| --- | --- |
| Nickname, display name, avatar, team, results in public tournaments | Anyone |
| Email address | Only Supabase Auth holds it; the backend reads it to send a notification |
| Steam id, OpenDota account id | The owner, through the API. The database grant is wider; see "Not done" |
| Linked Discord account | The owner |
| Invitation email, registration contact, join-request message | The captain and the tournament's managers |
| A player's own imported games and personal statistics | The owner |
| Notifications | The recipient |
| Audit log | Admins |
| Client address | Nobody; it is kept only as a short-lived rate-limit counter |

- A public answer is built from a list of allowed fields. It is never a whole database row.
- Professional players of the replayed season appear under their public handles and have no account; see
  [the decision](../decisions/0027-real-names-no-accounts.md).

## Secrets

- They are environment variables of the backend. [Configuration](../reference/configuration.md) marks each one.
- `.env` files are ignored by Git. `.env.example` holds names and no values.
- An invitation is stored as a hash of its token, not as the token.
- To replace one: [Rotate a secret](../how-to/rotate-a-secret.md).

## Checks on every pull request

| Check | Tool |
| --- | --- |
| Roles, object access and database rights | The security integration tests above |
| Frontend dependencies with a high or critical finding | `npm audit`; such a finding fails the build |
| Backend dependencies | A CycloneDX list of them, scanned by OSV-Scanner |
| Static analysis | The SonarQube workflow, when its token is set |

## Not done

- **No outside review.** The checks are the project's own tests and scanners. No penetration test is recorded.
- **No Content-Security-Policy header** is set by the frontend or the backend.
- **Steam ids in the database grant.** The public key can read `steam_id` and `opendota_account_id` of every
  profile through the data API (V50, V51), although the API returns them only to their owner.
- **One manual step:** closing Flyway's history table to the data API is a script that the owner runs on a hosted
  project (`supabase/post_flyway_hardening.sql`).
- **Not rehearsed:** secret rotation and rollback were never tried on the hosted demo.
- The issue "09. Odpravi high production dependency ranljivosti" is still open.
- The older security model lists gaps G-10 to G-15 as open. Their issues are closed, and the defenses above cover
  them, but that table was not updated.

## Where to look

| What | Where |
| --- | --- |
| Route rules | `config/SecurityConfig.java` |
| Sign-in | [Authentication](authentication.md) |
| Roles, capabilities and object checks | [Authorization](authorization.md) |
| Database rights of the browser roles | Migrations V35, V36, V40, V41, V50 and V51 |
| Rate limits and client addresses | `common/security/RequestRateLimiter.java`, `ClientIpAddressResolver.java` |
| Audit log | [audit-log.md](../audit-log.md) |
| The full model: every table, role and field | [security-and-role-model.md](../security-and-role-model.md) (in Slovenian) |

Why it is built this way: [roles and capabilities](../decisions/0001-roles-and-capabilities.md) ·
[the backend owns all writes](../decisions/0003-backend-owns-all-writes.md) ·
[two sign-in paths](../decisions/0004-two-sign-in-paths-one-profile.md) ·
[audit by trigger](../decisions/0015-audit-by-trigger.md).
