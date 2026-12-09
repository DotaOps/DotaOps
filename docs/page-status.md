# Page status

How current the pages are, what is known to be wrong, and what is missing.

Back to the [documentation map](../README.md).

## How to read "current"

- A page that was checked against the code has a **status line** under its title, with the date and the commit of
  the check. The pages under `architecture/`, `features/`, `tutorials/`, `how-to/`, `reference/` and `evidence/` have one, except
  the list pages.
- A status of **draft** means that the steps were written from the code and the settings, and were not run.
- For any other page, the date of its last commit says when it was last correct:

  ```powershell
  git log -1 --format=%cs -- docs/observability.md
  ```

- If a page and the code disagree, the code is right.
- If a page and `api/openapi.json` disagree, the OpenAPI file is right.

## Known problems

| Page | Problem |
| --- | --- |
| [demo-script.md](demo-script.md), section 2 | Written before analytics was closed to organizers. The section is marked |
| [hosted-demo.md](hosted-demo.md), section 1 | The sizes were measured with 42 migrations. The schema has grown since |
| [backend-my-team-api.md](backend-my-team-api.md), [sonarqube.md](sonarqube.md) | Not revised since June 2026 |
| [release-baseline.md](release-baseline.md), sections 2 to 4 and 7 | A snapshot of 17 August 2026, not current rules |
| [Roll back a release](how-to/roll-back.md), [Rotate a secret](how-to/rotate-a-secret.md) | Drafts: no step was run |
| [Requirements and their proof](evidence/requirements.md) | Draft: the rows are not yet compared with the thesis proposal |
| [Respond to an incident](how-to/respond-to-an-incident.md) | Only the health checks were tested; the steps on the hosts were not |
| [Glossary](reference/glossary.md) | The Slovenian words are proposals; check them before using them in the thesis |
| [Import a match](tutorials/import-a-match.md) | The player's own import (with a Steam account) is not covered |

## Pages still in Slovenian

They are translated when they are next revised.

- [security-and-role-model.md](security-and-role-model.md)
- [analytics-source-and-scope.md](analytics-source-and-scope.md)
- [backend-analytics-api.md](backend-analytics-api.md)
- [backend-my-team-api.md](backend-my-team-api.md)
- [backend-storage-upload-api.md](backend-storage-upload-api.md)
- [backend-demo-seed.md](backend-demo-seed.md)
- [release-baseline.md](release-baseline.md)
- [FINAL_PROJECT_AUDIT_2026-12-07_65dd464.md](FINAL_PROJECT_AUDIT_2026-12-07_65dd464.md) (dated evidence; it stays
  as it is)

Each has a short English page in front of it: see [Features](features/README.md) and
[Architecture](architecture/README.md).

## Not written yet

| Page | Where it will go |
| --- | --- |
| Contribution statement: who built what | [Evidence](evidence/README.md) |
| How-to guides: add an endpoint, run with Docker | [How-to guides](how-to/README.md) |
| Diagrams: one data model diagram per area; the trust boundary | `architecture/` |

## Rules for a page

- One topic. If a page needs a second "In short", it is two pages.
- About two screens. Tables and lists before paragraphs.
- Start with what the reader gets, then "In short" in three bullets.
- End with "Where to look": the code, the endpoints, the tests and the related pages.
- State a fact in one place and link to it from the others.

The full rules and templates are in [documentation-guide.md](documentation-guide.md).
