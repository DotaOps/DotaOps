# Deploy a new version

How a change reaches the hosted demo.

> **Status:** current · **Verified:** 9 December 2026 against the settings of the two hosting projects and their
> last deployments. No deployment was made for this page.

## In short

- **A merge into `main` is the deployment.** Both hosts watch the branch and build by themselves.
- The backend deploys only after the CI checks of the commit pass.
- A database migration is deployed with the backend: Flyway applies it when the new backend starts.

## What happens after a merge

| Part | Host | Builds from | Starts when | Takes |
| --- | --- | --- | --- | --- |
| Backend | Render, service `DotaOps`, Frankfurt | `backend/Dockerfile` | The checks on `main` pass | About 4 minutes |
| Frontend | Vercel, project `dotaops-frontend` | The `main` branch | At once | Not measured |
| Database | Supabase | The migrations in the backend | The new backend starts | Seconds |

Render marks the new backend live only when `/actuator/health/readiness` answers.

A push to `development` does not change the demo. Vercel may build a preview of it at another address.

## Steps

1. **Check the candidate.** On `development`, the backend and frontend workflows are green.
2. **Open a pull request** from `development` into `main`. Wait for its checks.
3. **Merge it.** Note the full commit SHA of the merge.
4. **Wait.** Render starts a few minutes after the merge, when the checks on `main` have passed.
5. **Check the result** with the table below.
6. **Record the deployment:** environment, component, commit, time and status.
   [release-baseline.md](../archive/release-baseline.md), section 6, lists the fields (in Slovenian).

## Check the result

| Check | Expect |
| --- | --- |
| `https://dotaops.onrender.com/api/health` | `200` |
| `https://dotaops.onrender.com/actuator/health/readiness` | `200` |
| Render's deploy list | The newest deploy is "live" and names your commit |
| Vercel's deployment list | The newest production deployment is "Ready" and names your commit |
| <https://dotaops-frontend.vercel.app/turnirji> | The tournament list loads |
| A game page from the list | It loads with its timeline |

```powershell
curl.exe -s -o NUL -w "%{http_code}" https://dotaops.onrender.com/actuator/health/readiness
```

## When the change has a migration

- Flyway runs it once, at the start of the new backend, inside the hosted database.
- If it fails, the new backend does not become ready and the deploy fails. Read the deploy's log on Render.
- A migration cannot be taken back by deploying older code. See [Roll back a release](roll-back.md).
- Never edit a migration that `main` already has. Add a new one.

## When only a setting changes

| Where | What to do |
| --- | --- |
| Backend | Change the environment variable in Render's dashboard and choose to deploy when you save |
| Frontend | Change it in Vercel's project settings, then redeploy. A `NEXT_PUBLIC_` value is fixed at build time |

Secrets are covered in [Rotate a secret](rotate-a-secret.md).

## Not covered

- Creating the hosting projects from nothing. [hosted-demo.md](hosted-demo.md) has the database part.
- Deploying with `docker-compose.yml`. The file exists, and that path was not tested.

Related: [Deployment](../architecture/deployment.md), [Hosting decision](../decisions/0011-hosting.md),
[CI workflows](../../.github/workflows/README.md).
