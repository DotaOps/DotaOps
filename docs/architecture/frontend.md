# Frontend

How the Next.js frontend is organized and how it reaches the API.

> **Status:** current · **Verified:** 9 December 2026 against the code at `f24a113`

## In short

- Next.js 16 with the App Router and React 19, written in TypeScript.
- It holds no business rules. Every list, form and action calls the backend.
- It talks to Supabase for two things only: email sign-in and image upload.
- Route names are Slovenian (`/turnirji`, `/ekipe`); the interface text is English.

## Routes

| Route | Page | Who can open it |
| --- | --- | --- |
| `/`, `/login`, `/register` | Landing page and sign-in | Anyone |
| `/turnirji`, `/turnirji/[slug]` | Tournament list and tournament page | Anyone |
| `/stats/...` | Public statistics, game and series pages | Anyone |
| `/draft-simulation` | Draft simulation | Anyone |
| `/dashboard`, `/profile`, `/obvestila` | Start page, profile, notification inbox | Signed in |
| `/ekipe` | Team management | Signed in |
| `/analitika` | Personal and team analytics | Signed in |
| `/organizator` | Tournament management | Organizer or admin |
| `/admin/audit` | Audit log | Admin |

`lib/route-access.ts` sorts every path into one of these groups, and `components/app-shell.tsx` applies it.
This only decides what the interface shows. The backend checks every request again.

## Folders

All paths are under `frontend/src/`.

| Folder | Holds |
| --- | --- |
| `app/` | One folder per route, plus three route handlers under `app/api/` |
| `components/` | Interface components, grouped by area (`tournaments/`, `stats/`, `organizer/`, ...) |
| `lib/*-data.ts` | Functions that call the backend |
| `lib/*-parse.ts`, `lib/*-model.ts` | Checking and shaping of API responses |
| `lib/supabase/` | Supabase clients for the browser and the server |
| `proxy.ts` | Refreshes the Supabase session on every page request |

## How it calls the backend

`lib/api.ts` is the single place that sends requests.

| Caller is signed in with | A request from the browser goes |
| --- | --- |
| Email (Supabase) | Straight to the backend, with `Authorization: Bearer <token>` |
| Steam | To the route handler `/api/steam/backend/...`, which forwards the session cookie to the backend |
| Nothing | Straight to the backend, public endpoints only |

A server-rendered page reads the same credentials from the request's cookies and calls the backend directly.

Server-rendered pages use `NEXT_SERVER_API_URL`; the browser uses `NEXT_PUBLIC_API_URL`.

## Where to look

| What | Where |
| --- | --- |
| Request helper and error type | `lib/api.ts` |
| Route groups | `lib/route-access.ts` |
| Steam route handler | `app/api/steam/[...parts]/route.ts` |
| Unit tests | `lib/*.test.ts` |
| End-to-end tests | `frontend/cypress/e2e/` |
| How to run and test | [frontend/README.md](../../frontend/README.md) |

Related: [Authentication](authentication.md), [API conventions](api-conventions.md),
[every route](../reference/frontend-routes.md).
