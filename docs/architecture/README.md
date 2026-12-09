# Architecture

The parts of DotaOps, what each one is responsible for, and how they talk to each other.

> **Status:** current · **Verified:** 9 December 2026 against the code at `f24a113`

## The system on one page

```mermaid
flowchart LR
  user["Browser"]
  web["Next.js frontend<br/>pages and route handlers"]
  api["Spring Boot backend<br/>REST API and background jobs"]
  auth["Supabase Auth"]
  db[("PostgreSQL")]
  storage["Supabase Storage"]
  opendota["OpenDota"]
  steam["Steam OpenID"]
  out["Resend and Discord"]

  user -->|"pages"| web
  user -->|"email sign-in"| auth
  user -->|"REST with a bearer token"| api
  user -.->|"image upload with a signed URL"| storage
  web -->|"REST from the server, Steam session"| api
  api -->|"SQL"| db
  api -->|"signed URLs, cleanup"| storage
  api -->|"games, heroes"| opendota
  api -->|"sign-in check"| steam
  api -->|"email, direct messages"| out
```

## Four things to remember

- **The backend is the only writer.** Every change of business data goes through the Spring Boot API. The browser
  uses Supabase only to sign in and to upload an image.
- **The database owns the rules that must never break.** Constraints and unique indexes hold them even when a code
  path forgets to check.
- **Slow work runs in the background.** Imports and notifications are rows in a queue table; a worker picks them up.
- **Analytics are computed on read.** The endpoints run SQL over the stored games. Nothing is cached.

Each of these is a recorded decision. See [the decision records](../decisions/README.md).

## Pages

| Page | It answers |
| --- | --- |
| [Backend](backend.md) | How is the backend code organized? |
| [Frontend](frontend.md) | How is the frontend organized, and how does it reach the API? |
| [Data model](data-model.md) | Which tables exist, and how do they relate? |
| [Security overview](security.md) | What is protected, from whom, and with what? |
| [Authentication](authentication.md) | How does a request prove who sent it? |
| [Authorization](authorization.md) | Who may do what, and where is that decided? |
| [Background jobs](background-jobs.md) | What runs without a request? |
| [API conventions](api-conventions.md) | What do all endpoints have in common? |
| [Deployment](deployment.md) | Where does each part run? |
| [Monitoring](monitoring.md) | How do you see that it is healthy? |
| [Use cases](use-cases.md) | Who uses it, and for what? |
| [Diagrams](diagrams.md) | Where is each diagram, by kind? |

For what the application does, part by part, see [Features](../features/README.md).
