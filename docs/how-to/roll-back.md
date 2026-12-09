# Roll back a release

What to do when a deployment made the hosted demo worse.

> **Status:** draft · **Written:** 9 December 2026 from the hosting settings and the code. No rollback was run for
> this page.

## In short

- **Code can go back. Data cannot.** The frontend and the backend return to an earlier commit; the database keeps
  every migration that ran.
- The safest rollback is a **revert commit** on `main`. It uses the normal deployment and leaves a record.
- The dashboards of both hosts can switch back faster. Use them when the demo is down and minutes count.

## First: which kind of release was it?

| The release | Roll back with |
| --- | --- |
| Changed only the frontend | Vercel, or a revert |
| Changed the backend, no migration | Render, or a revert |
| Added a migration that only **adds** (table, column, index) | A revert. The older code ignores what was added |
| Added a migration that **removes, renames or rewrites** | No rollback. Fix forward with a new migration |

## Revert on `main`

1. Find the merge commit of the release:

   ```powershell
   git log --merges -5 --format="%h %s" origin/main
   ```

2. On a branch from `main`, revert it. `-m 1` keeps the side of `main`:

   ```powershell
   git revert -m 1 <merge commit>
   ```

3. Open a pull request into `main`, wait for the checks, merge.
4. Both hosts deploy the revert. Check the result as in [Deploy a new version](deploy.md).

Do not delete the migration files in the revert when the migration already ran on the hosted database. Keep them,
and revert only the code that uses them.

## Faster: the dashboards

| Part | Where | Note |
| --- | --- | --- |
| Frontend | Vercel, the project's deployments: promote an earlier production deployment | Earlier production deployments were listed as rollback candidates on 9 December 2026 |
| Backend | Render, the service's deploys: roll back to an earlier deploy | Check afterwards that automatic deploys are still on |

After a dashboard rollback, `main` still holds the bad commit. The next merge deploys it again. Follow up with the
revert above.

## The database

- Flyway has no "undo" in this project. A migration is taken back by a **new** migration.
- An older backend should start against a newer schema: Flyway's default setting accepts applied migrations that
  are newer than the code, and the project does not change that setting. Whether the older code then *works*
  depends on what the migration changed.
- Restoring a backup is not a rollback. It removes everything that was written since
  ([Back up and restore](back-up-and-restore.md)).

## Afterwards

- Record the rollback like a deployment, with the status "rolled-back"
  ([release-baseline.md](../archive/release-baseline.md), section 6, in Slovenian).
- Write down what failed and which check would have caught it.

## What was not tested

Nothing on this page was run. Before you rely on it, try once: a revert of a harmless commit, and each dashboard's
rollback. Then set the status line of this page to "current".
