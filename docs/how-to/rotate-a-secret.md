# Rotate a secret

Replace a key or password of the hosted demo, for example after it was shown on a screen or pasted into a chat.

> **Status:** draft · **Written:** 9 December 2026 from `application.properties`, `.env.example` and the code. No
> secret was rotated for this page.

## In short

- Secrets live in the dashboards of the hosts, never in the repository. `.env` is ignored by Git.
- The order is always: **make the new one, set it, check, then disable the old one.**
- Some rotations sign people out. The table says which.

## The secrets

| Variable | Issued by | Set on | Effect of a rotation |
| --- | --- | --- | --- |
| `SUPABASE_DB_PASSWORD` | Supabase, database settings | Render | The backend cannot connect until the new value is set |
| `SUPABASE_SERVICE_ROLE_KEY` | Supabase, API keys | Render | Image uploads are refused until it is set |
| `SUPABASE_JWT_SECRET` | Supabase, API settings | Render | Everyone who signed in with email is signed out. Not needed when `SUPABASE_JWKS_URI` is used |
| `STEAM_SESSION_JWT_SECRET` | You | Render | Everyone who signed in with Steam is signed out |
| `STEAM_WEB_API_KEY` | Steam | Render | Steam profile data is not refreshed until it is set |
| `RESEND_API_KEY` | Resend | Render | Emails fail and are tried again, up to 5 times |
| `DISCORD_BOT_TOKEN`, `DISCORD_OAUTH_CLIENT_SECRET` | Discord developer portal | Render | Discord messages and account linking fail meanwhile |
| `DOTAOPS_PROXY_KEY` | You | Render **and** Vercel | Rate limits count the frontend server as one visitor until both match |
| `OPENDOTA_API_KEY` | OpenDota | Render | Optional. Without it the free limit applies |

`NEXT_PUBLIC_SUPABASE_PUBLISHABLE_KEY` and `NEXT_PUBLIC_SUPABASE_ANON_KEY` are public by design. They are in every
visitor's browser. The database protects itself against them
([The backend owns all writes](../decisions/0003-backend-owns-all-writes.md)).

## Steps

1. **Make the new value.** For a secret that you issue yourself, 48 random bytes (PowerShell 7):

   ```powershell
   [Convert]::ToBase64String([System.Security.Cryptography.RandomNumberGenerator]::GetBytes(48))
   ```

2. **Set it** in the host's dashboard. On Render, choose to deploy when you save. On Vercel, redeploy
   afterwards.
3. **Check** with the row for that secret below.
4. **Disable the old value** where it was issued, if the provider keeps both for a while.
5. **Update your own copies:** the password manager, and the local `.env` if it points to the hosted project.

## Check

| Secret | Check |
| --- | --- |
| Database password | `/actuator/health/readiness` answers `200` |
| Service role key | Upload an avatar |
| Supabase JWT secret | Sign in with email, then open the dashboard |
| Steam session secret | Sign in with Steam |
| Resend, Discord | Send a test notification as an admin ([Notifications](../features/notifications.md)) |
| Proxy key | Open a public page; no visitor gets `429` under normal use |

## Rules of the Steam session secret

The backend checks it at startup. On an `https` site it refuses to start unless the secret:

- has at least 32 bytes, and
- differs from `SUPABASE_JWT_SECRET`.

## If a secret reached the repository

1. Rotate it first. Removing the commit does not make a pushed secret private again.
2. Then remove it from the files, and tell whoever has a clone.

Related: [Authentication](../architecture/authentication.md), [Deployment](../architecture/deployment.md),
[Deploy a new version](deploy.md).
