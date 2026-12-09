# Database: identity and teams

The seven tables of users and teams. Part of the [database reference](database.md).

> **Status:** current · **Verified:** 9 December 2026 against a local database at migration V55

## In short

- `profiles` is the application's user. A Supabase login in `auth.users` points to it, and may be missing.
- A team keeps its history: members are deactivated and teams are disbanded, never deleted.
- The database itself refuses a second active team for one player.

## Diagram

```mermaid
erDiagram
    auth_users ||--o| profiles : "signs in as"
    profiles ||--o{ profile_external_accounts : "links"
    profiles ||--o{ teams : "captains"
    teams ||--o{ team_members : "has"
    profiles ||--o{ team_members : "is"
    teams ||--o{ team_invitations : "sends"
    profiles ||--o{ team_invitations : "receives"
    teams ||--o{ team_join_requests : "receives"
    profiles ||--o{ team_join_requests : "files"
    teams ||--o{ team_manual_players : "lists"
```

## Tables

| Table | One row is | Since |
| --- | --- | --- |
| `profiles` | One user: nickname, role, avatar, Steam id | V1 |
| `profile_external_accounts` | One linked account: Steam, OpenDota, Discord or email | V2 |
| `teams` | One team: name, tag, slug, captain, images | V1 |
| `team_members` | One membership of a profile in a team, active or past | V1 |
| `team_invitations` | One invitation, to a profile or to an email address | V2 |
| `team_join_requests` | One request of a player to join a team | V26 |
| `team_manual_players` | One player without an account, added by the captain | V26 |

## Rules the database enforces

| Table | Rule |
| --- | --- |
| `profiles` | `auth_user_id`, `steam_id` and `opendota_account_id` are unique when present |
| `profiles` | `role` is `player`, `organizer` or `admin`; nickname has 2 to 40 characters; `steam_id` has 17 digits |
| `profile_external_accounts` | One account of a provider belongs to one profile; one primary account for each provider |
| `teams` | `name` and `slug` are unique; `opendota_team_id` is unique when present |
| `team_members` | One active row for a profile in a team, and one active team for a profile |
| `team_invitations` | One pending invitation for a team and an invited profile or email |
| `team_join_requests` | One pending request for a team and a player |

## Columns worth knowing

| Column | Meaning |
| --- | --- |
| `profiles.id` | The id that every business table points to |
| `profiles.auth_user_id` | The Supabase login; `null` when the profile has none, as for the players of the replayed season |
| `teams.captain_profile_id` | The captain; captaincy is not a global role |
| `teams.created_by` | Points to `auth.users`, not to `profiles` |
| `teams.disbanded_at` | Set when a team is closed; the row stays |
| `team_members.is_active`, `left_at` | Membership ends by deactivation |
| `team_invitations.token_hash` | Only the hash of the invitation token is stored |
| `profiles.avatar_path`, `teams.logo_path`, `teams.banner_path` | The stored object in Supabase Storage |

## Where to look

| What | Where |
| --- | --- |
| Repositories | `profile/repository/`, `team/repository/` in the backend |
| Tests of the rules | `OneActiveTeamIntegrationTest`, `DatabasePolicyIntegrationTest` |
| Features | [Accounts and profiles](../features/accounts-and-profiles.md), [Teams](../features/teams.md) |

Why it is built this way: [one profile for two sign-in paths](../decisions/0004-two-sign-in-paths-one-profile.md),
[closed, not deleted](../decisions/0021-closed-not-deleted.md).
