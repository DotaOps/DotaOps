# Archive

Documents that describe the project at one date. They are kept as a record and are not updated.

> **Status:** current · **Verified:** 9 December 2026

For the documentation of the system as it is now, start at the [documentation index](../README.md).

| Document | Language | Date | What it was |
| --- | --- | --- | --- |
| [project-current-state-overview.md](project-current-state-overview.md) | Slovenian | 3 June 2026 | A snapshot of the whole project: stack, architecture, database, flows, tests and risks |
| [backend-guide.md](backend-guide.md) | Slovenian | until 9 December 2026 | The index of the backend documents |
| [backend-my-team-api.md](backend-my-team-api.md) | Slovenian | June 2026 | The team routes of the signed-in player. Not revised since; the routes are in [the OpenAPI document](../api/README.md) and on [Teams](../features/teams.md) |
| [release-baseline.md](release-baseline.md) | Slovenian | 17 August 2026 | The release baseline and branch strategy as checked on that day. Today's steps are in [Deploy a new version](../how-to/deploy.md) |
| [reports/DotaOps-project-review-2026-12-04.md](reports/DotaOps-project-review-2026-12-04.md) | English | 4 December 2026 | A review of commit `219ed4b` |
| [reports/DotaOps-session-handoff-2026-12-06.md](reports/DotaOps-session-handoff-2026-12-06.md) | English | 4–6 December 2026 | Working notes on the analytics data work |
| [reports/Iteracija_1_DotaOps_pregled.md](reports/Iteracija_1_DotaOps_pregled.md) | Slovenian | 13 May 2026 | The report of the first course iteration |
| `reports/Iteracija_*.docx` (7 files) | Slovenian | May 2026 | Backend and frontend reports of course iterations 1 to 4, as Word files |
| `diagrams/*.png` (4 files) | Slovenian | 5 June 2026 | Use case, activity, sequence and deployment diagrams, as images without source files |

The four diagrams show the design of June 2026. Their routes are not the routes of the API today, the deployment
they show is not the one in use, and they draw imports and notifications inside the request, where background
workers handle them now.

## Rules

- A page here is not edited after it is archived. The exceptions are the status line at its top and the relative
  links that the move would otherwise have broken.
- A link in an archived page was valid on the page's date. Links to source files open the code as it is today, and
  some of those files no longer exist. The link check skips this folder.
- A page moves here with `git mv`, so `git log --follow` still shows its history.
