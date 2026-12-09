# Admin tools

What an admin can do that nobody else can.

> **Status:** current · **Verified:** 9 December 2026 against the code at `f24a113`

## In short

- An admin can read and manage every tournament, and manage every team.
- A few tools exist only for admins. Most of them are API requests without a screen.
- A full admin console is not built.

## The tools

| Tool | Request | Screen |
| --- | --- | --- |
| Read the audit log | `GET /api/admin/audit-logs` | `/admin/audit` |
| Sync the hero catalog | `POST /api/admin/heroes/sync` | None |
| Import one game on its own | `POST /api/match-imports` | None |
| Send a test notification | `POST /api/admin/notifications/test` | None |
| Run the notification worker once | `POST /api/admin/notifications/outbox/process` | None |
| Refresh the old analytics views | `POST /api/admin/analytics/refresh` | None |
| Read system-wide analytics | `GET /api/organizer/analytics` | In the analytics page |

## The audit log

`audit_log` answers who changed what, on which row, and in which request.

- A database trigger writes one row for every insert, update and delete on the audited tables.
- The row is written in the same transaction as the change. A change that is rolled back leaves no row.
- Each row names the actor: a user, or a background job such as `match-import-worker`.
- Sensitive columns are replaced by `"[redacted]"` in the snapshots.
- Nobody can change or delete a row of the log, including admins.

The page `/admin/audit` filters by table, record, actor, action and time.

## How someone becomes an admin

No request grants the role. It is set directly in `profiles.role` by whoever operates the database. The demo seed
has an admin profile without a login.

## Not built

- An admin console for users, teams and tournaments.
- A view of the notification outbox with requeue.
- A screen for data-quality problems of imports.

These are open issues. See [open-issues-plan.md](../plans/open-issues-plan.md).

## Where to look

| What | Where |
| --- | --- |
| Audit view | `audit/web/AdminAuditLogController.java`, `frontend/src/components/admin-audit-page.tsx` |
| Audit actor | `common/audit/AuditingTransactionManager.java`, `AuditContext.java` |
| Full description of the audit log | [audit-log.md](../reference/audit-log.md) |
| Tests | `AuditIntegrationTest`, `AdminAuditLogControllerTest`, `AdminAuditLogRepositoryIntegrationTest` |

Related: [Hero catalog](hero-catalog.md), [Notifications](notifications.md),
[The audit log is written by a database trigger](../decisions/0015-audit-by-trigger.md).
