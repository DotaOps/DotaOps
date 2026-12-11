# How-to guides

Steps for one task each. They assume that you know what the part is; if not, read its
[feature page](../features/README.md) first.

Back to the [documentation map](../../README.md).

## Learn by doing

Three tutorials, in order. Each one starts where the last one ended.

| # | Tutorial | You end with |
| --- | --- | --- |
| 1 | [Run DotaOps locally](../tutorials/run-locally.md) | A running app with demo data |
| 2 | [Run a tournament](../tutorials/run-a-tournament.md) | A finished four-team bracket |
| 3 | [Import a match](../tutorials/import-a-match.md) | A real game on its game page |

## Run and test

| Task | Page |
| --- | --- |
| Run and test the backend; add a migration | [backend/README.md](../../backend/README.md) |
| Run and test the frontend | [frontend/README.md](../../frontend/README.md) |
| Run the backend and the frontend in containers | [run-with-docker.md](run-with-docker.md) |
| Add an API route, with its access rule, tests and OpenAPI entry | [add-an-endpoint.md](add-an-endpoint.md) |
| Start the local Supabase stack; use the Supabase CLI | [supabase/README.md](../../supabase/README.md) |
| Work against a hosted Supabase project | [local-supabase-development.md](local-supabase-development.md) |
| Run the SonarQube analysis | [sonarqube.md](sonarqube.md) |

## Load data

| Task | Page |
| --- | --- |
| Load, reset and verify the demo seed | [backend-demo-seed.md](backend-demo-seed.md) (in Slovenian) |
| Load a professional season and recompute its statistics | [tools/replay/README.md](../../tools/replay/README.md) |

## Operate

| Task | Page | Tested |
| --- | --- | --- |
| Back up and restore the database | [back-up-and-restore.md](back-up-and-restore.md) | Yes, on a local stack |
| Deploy a new version | [deploy.md](deploy.md) | No; written from the hosting settings |
| Roll back a release | [roll-back.md](roll-back.md) | No |
| Rotate a secret | [rotate-a-secret.md](rotate-a-secret.md) | No |
| Respond to an incident | [respond-to-an-incident.md](respond-to-an-incident.md) | Health checks only, on a local stack |
| Recover stuck or failed imports | [recover-stuck-imports.md](recover-stuck-imports.md) | Yes, on a local stack |
| Recover notifications | [recover-notifications.md](recover-notifications.md) | Yes, on a local stack, without the real providers |
| Understand an alert | [observability.md](../reference/observability.md), section 7 | |
| Load and check the hosted demo | [hosted-demo.md](hosted-demo.md) | |
| Walk through the demo at the defense | [demo-script.md](demo-script.md) | |
| Understand what each CI workflow checks | [.github/workflows/README.md](../../.github/workflows/README.md) | |
