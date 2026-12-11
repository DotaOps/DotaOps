# Run with Docker

Run the backend and the frontend as two containers, against the local Supabase stack on your machine. The backend
container is built from the same `backend/Dockerfile` that the hosted demo runs.

> **Status:** current · **Verified:** 11 December 2026 at `8a1904c` · **Last executed:** 11 December 2026 with
> Docker Engine 29.1 on Windows, against a scratch database in the local stack; a new account signed in and reached
> its dashboard

Back to [How-to guides](README.md).

## Before you start

- Docker Desktop is running.
- The local Supabase stack is running. Compose has no database of its own. Start the stack with step 2 of
  [Run DotaOps locally](../tutorials/run-locally.md), and keep the `PUBLISHABLE_KEY` that `status -o env` prints.
- Ports 3000 and 8080 are free. Stop a backend or frontend that you started with `mvnw` or `npm run dev`.
- Your machine resolves `host.docker.internal`. Docker Desktop adds it to the hosts file on Windows and macOS; on
  Windows, look for it in `C:\Windows\System32\drivers\etc\hosts`.

## Why the addresses change

Inside a container, `127.0.0.1` is the container itself. The containers reach the stack on your machine through
`host.docker.internal`, and your browser uses the same name so that the frontend has one Supabase address.

| Caller | Calls | Address |
| --- | --- | --- |
| Backend container | The database | `host.docker.internal:54322` |
| Backend container | Supabase Auth's signing keys | `http://host.docker.internal:54321/auth/v1/.well-known/jwks.json` |
| Frontend container and your browser | Supabase Auth | `http://host.docker.internal:54321` |
| Frontend container | The backend | `http://backend:8080/api`, the Compose default |
| Your browser | The backend | `http://localhost:8080/api`, the Compose default |

The tokens still name `http://127.0.0.1:54321/auth/v1` as their issuer. The backend therefore gets the issuer and
the address of the keys as two settings.

## Steps

1. **Create `.env.docker.local`** in the repository root. Git ignores it, because it matches `.env*.local`.

   ```properties
   SUPABASE_DB_URL=jdbc:postgresql://host.docker.internal:54322/postgres
   SUPABASE_DB_USER=postgres
   SUPABASE_DB_PASSWORD=postgres
   NEXT_PUBLIC_SUPABASE_URL=http://host.docker.internal:54321
   SUPABASE_JWT_ISSUER=http://127.0.0.1:54321/auth/v1
   SUPABASE_JWKS_URI=http://host.docker.internal:54321/auth/v1/.well-known/jwks.json
   NEXT_PUBLIC_SUPABASE_PUBLISHABLE_KEY=<publishable-key>
   ```

   `<publishable-key>` is the `PUBLISHABLE_KEY` of the stack. The user and password `postgres` are those of the
   local stack only.

   Do not use `.env` for this. Compose reads `.env` when you name no other file, and the `.env` of the tutorial
   sends the backend to `127.0.0.1`, which inside the container finds nothing.

2. **Build and start both containers** from the repository root:

   ```powershell
   docker compose --env-file .env.docker.local up --build --detach
   ```

   Compose warns that `NEXT_PUBLIC_SUPABASE_ANON_KEY`, `SUPABASE_JWT_SECRET` and `SUPABASE_SERVICE_ROLE_KEY` are not
   set.
   The local stack needs none of them. The build took under three minutes on the test machine, with the base
   images already downloaded. It ends with:

   ```text
   Container dotaops-backend  Started
   Container dotaops-frontend  Started
   ```

3. **Wait for the backend.** On its first start it applies every migration and reads the hero list from OpenDota,
   which takes about 15 seconds. Its log is JSON:

   ```powershell
   docker logs dotaops-backend | Select-String "Started BackendApplication"
   ```

## Check that it worked

```powershell
curl.exe http://localhost:8080/api/health
```

```json
{"timestamp":"2026-12-11T09:58:34.984422618Z","service":"dotaops-backend","status":"ok"}
```

Open <http://localhost:3000/login> and sign in with an account of the local stack: a demo account after you load
the seed ([step 5 of the tutorial](../tutorials/run-locally.md#5-load-the-demo-data)), or one you create on the register page. The
dashboard opens.

To stop both containers:

```powershell
docker compose --env-file .env.docker.local stop
```

## If it fails

| Symptom | Cause | Fix |
| --- | --- | --- |
| The backend stops with a database connection error | Compose read `.env`, or `SUPABASE_DB_URL` is empty | Pass `--env-file .env.docker.local` to every `docker compose` command |
| Every signed-in request answers `401` | The issuer differs from the tokens', or the backend cannot reach the keys | Copy `SUPABASE_JWT_ISSUER` and `SUPABASE_JWKS_URI` exactly as in step 1 |
| The login page cannot reach Supabase | Your machine does not resolve `host.docker.internal` | In Docker Desktop, turn on adding the `*.docker.internal` names to the hosts file |
| `port is already allocated` | A backend or frontend is already running on 8080 or 3000 | Stop it, then run step 2 again |
| A change to a `NEXT_PUBLIC_` value has no effect | The frontend image holds those values from its build | Run step 2 again; `--build` rebuilds the image |

## Not covered

- **Image uploads** need `SUPABASE_SERVICE_ROLE_KEY`, which this file leaves out. Without it, uploads are off.
- **Steam sign-in** was not tried in containers.
- **Linux** has no `host.docker.internal` by default. Compose would need `extra_hosts: host.docker.internal:host-gateway`
  on both services; that was not tested.

Related: [Run DotaOps locally](../tutorials/run-locally.md) · [Deployment](../architecture/deployment.md) ·
[Backend configuration](../reference/configuration-backend.md)
