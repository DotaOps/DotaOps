# Accounts and profiles

How a person gets an account, and what the profile holds.

> **Status:** current · **Verified:** 9 December 2026 against the code at `f24a113`

## In short

- An account is a **login** (email or Steam) plus one **profile**.
- The profile is the user everywhere else in the application: teams, registrations and statistics point to it.
- A profile can link Steam, OpenDota and Discord accounts.

## Who can do what

| Action | Who |
| --- | --- |
| Register and sign in | Anyone |
| Read a public profile | Anyone |
| Create and edit their own profile | The signed-in user |
| Turn on the organizer role for their own profile | A player |
| Link Steam, sync OpenDota, link Discord, upload an avatar | The signed-in user |

## How it works

1. The user signs in with email or Steam. See [Authentication](../architecture/authentication.md).
2. The profile is created at registration or at the first sign-in. A Steam sign-in takes the nickname and avatar
   from Steam.
3. With Steam linked, the backend derives the OpenDota account id and reads the player's OpenDota profile in the
   background.
4. The user can later change the nickname, display name and avatar on `/profile`.

## Rules

- A nickname has 2 to 40 characters and is unique.
- A Steam id has exactly 17 digits. One Steam account belongs to one profile.
- A user can choose `player` or `organizer`. The role `admin` cannot be chosen, and `captain` is not a role.
- OpenDota sync needs a linked Steam account.
- A public profile never shows the Steam id or the OpenDota account id. Only the owner reads them.

## Data

| Table | Holds |
| --- | --- |
| `profiles` | Nickname, display name, role, Steam id, OpenDota account id, avatar |
| `profile_external_accounts` | Linked accounts by provider, with which one is primary and which one signs in |

## Where to look

| What | Where |
| --- | --- |
| Code | `profile/service/ProfileService.java`, `profile/web/ProfileController.java`, `auth/steam/` |
| Endpoints | `/api/me/profile`, `/api/me/profile/organizer`, `/api/me/opendota/sync`, `/api/me/discord`, `/api/profiles` |
| Pages | `/register`, `/login`, `/profile` |
| Tests | `ProfileServiceTest`, `ProfileControllerTest`, `SteamAuthServiceTest`, `DiscordLinkIntegrationTest` |

Related: [Image uploads](image-uploads.md), [Notifications](notifications.md) for the Discord link,
[Authorization](../architecture/authorization.md) for the roles.
