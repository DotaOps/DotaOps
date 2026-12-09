# Requirements and their proof

> **Status:** draft · **Written:** 9 December 2026 from the code and the closed issues at `f24a113`. The list of
> requirements is not yet compared with the thesis proposal.

One row per thing the system must do: who does it, where, and what proves that it works.

## In short

- 25 requirements are built and have at least one automated test. One is experimental, and four planned screens
  are not built.
- "Walked through" means a person ran the flow in the browser on a fresh local stack on 9 December 2026.
- The routes and tables behind each row are on the feature page that the group links to.

## How to read a row

| Column | Meaning |
| --- | --- |
| Who | The role or capability that the action needs |
| Screen | The page address in the frontend |
| Proof | The backend test class and the Cypress spec that cover the flow |
| State | Built, experimental, or not built |

## Accounts and teams

Feature pages: [Accounts and profiles](../features/accounts-and-profiles.md), [Teams](../features/teams.md).

| # | Requirement | Who | Screen | Proof | State |
| --- | --- | --- | --- | --- | --- |
| 1 | Register and sign in with email and password | Anyone | `/register`, `/login` | `auth-smoke.cy.ts`; sign-in walked through | Built |
| 2 | Sign in with Steam, and link Steam to a profile | Anyone, player | `/login`, `/profile` | `SteamSessionSecurityIntegrationTest`, `SteamAuthControllerTest` | Built |
| 3 | Edit the profile and its picture | Signed in | `/profile` | `ProfileServiceTest`, `StorageUploadServiceTest` | Built |
| 4 | Create a team; invite, accept and remove members | Player, captain | `/ekipe` | `TeamRosterApiIntegrationTest`, `team-management.cy.ts` | Built |
| 5 | A player is in one active team at a time | Player | `/ekipe` | `OneActiveTeamIntegrationTest` | Built |
| 6 | Each role reaches only its own data | Every role | All | `SecurityMatrixApiIntegrationTest`, `SecurityMatrixDatabaseIntegrationTest` | Built |

## Tournaments

Feature pages: [Tournaments](../features/tournaments.md) and the three pages after it.

| # | Requirement | Who | Screen | Proof | State |
| --- | --- | --- | --- | --- | --- |
| 7 | Create, publish, start and finish a tournament | Organizer | `/organizator` | `TournamentDatabaseFlowIntegrationTest`, `organizer-smoke.cy.ts`; walked through | Built |
| 8 | Give other people rights on one tournament | Organizer | `/organizator` | `TournamentStaffServiceTest`, `RoleCapabilityPolicyIntegrationTest` | Built |
| 9 | Register a team for a tournament | Captain | `/turnirji/[slug]` | `TournamentRegistrationServiceTest`, `SecurityMatrixApiIntegrationTest`; walked through | Built |
| 10 | Approve, reject or waitlist a registration within the capacity | Organizer | `/organizator` | `RegistrationReviewConcurrencyIntegrationTest`; walked through | Built |
| 11 | Run a group stage with standings | Organizer | `/organizator` | `TournamentGroupStandingsIntegrationTest` | Built |
| 12 | Generate a bracket from seeds, with byes | Organizer | `/organizator` | `TournamentBracketGenerationIntegrationTest`, `BracketConcurrencyIntegrationTest`; walked through | Built |
| 13 | Schedule a match, enter its result, correct or cancel it | Organizer, referee | `/organizator` | `MatchManagementIntegrationTest`, `MatchActionConcurrencyIntegrationTest`; walked through | Built |
| 14 | The winner advances automatically, and the move is logged | System | `/organizator` | `MatchManagementIntegrationTest`; walked through | Built |
| 15 | Anyone can follow a public tournament; a draft stays hidden | Anyone | `/turnirji`, `/turnirji/[slug]` | `PublicPagesIntegrationTest`, `PublicTournamentLifecycleDatabaseIntegrationTest`, `public-tournament-pages.cy.ts` | Built |

## Games and statistics

Feature pages: [Match import](../features/match-import.md), [Public statistics](../features/public-statistics.md),
[Player and team analytics](../features/player-and-team-analytics.md).

| # | Requirement | Who | Screen | Proof | State |
| --- | --- | --- | --- | --- | --- |
| 16 | Import a game from OpenDota into a match | Organizer, referee | `/organizator` | `LinkedMatchImportIntegrationTest`, `organizer-linked-games.cy.ts`; walked through | Built |
| 17 | An import survives a failure of OpenDota or of the worker | System | None | `WorkerRecoveryIntegrationTest`, `MatchImportRepositoryIntegrationTest` | Built |
| 18 | Import a player's own recent games | Player | `/analitika` | `OwnMatchImportIntegrationTest`, `player-own-imports.cy.ts` | Built |
| 19 | Public tables of heroes, players, teams and tournaments | Anyone | `/stats` | `PublicStatsIntegrationTest`, `public-stats.cy.ts` | Built |
| 20 | A page for one game, with a win probability line | Anyone | `/stats/matches/[dotaMatchId]` | `PublicGamesIntegrationTest`, `public-stats-game.cy.ts`; walked through | Built |
| 21 | A player's own analytics: heroes, form, benchmarks, insights | Player | `/analitika` | `PersonalAnalyticsIntegrationTest`, `BenchmarkIntegrationTest`, `InsightFeedIntegrationTest`, `player-personal-analytics.cy.ts` | Built |
| 22 | Team analytics, and comparing two teams or players | Team member | `/analitika` | `TeamAnalyticsIntegrationTest`, `AnalyticsComparisonIntegrationTest`, `team-analytics.cy.ts` | Built |
| 23 | Estimate the result of a draft | Anyone | `/draft-simulation` | `draft-prediction.test.ts` | Experimental |

## Operations

Feature pages: [Notifications](../features/notifications.md), [Admin tools](../features/admin-tools.md).

| # | Requirement | Who | Screen | Proof | State |
| --- | --- | --- | --- | --- | --- |
| 24 | Notify people in the app, by email and by Discord | Signed in | `/obvestila` | `NotificationOutboxIntegrationTest`, `NotificationDeliveryIntegrationTest`, `player-notifications.cy.ts` | Built |
| 25 | Record who changed what | Admin | `/admin/audit` | `AuditIntegrationTest`, `AdminAuditLogRepositoryIntegrationTest` | Built |
| 26 | Health, metrics and alerts for an operator | Operator | None | `ObservabilityIntegrationTest`, the alert rule tests in CI | Built |
| 27 | An admin console for users, teams and tournaments | Admin | None | None | Not built |
| 28 | An operations overview for organizers | Organizer | None | None | Not built |
| 29 | An admin view of the notification outbox | Admin | None | None | Not built |
| 30 | A screen for data-quality problems of imports | Organizer | None | None | Not built |

## What is still to do on this page

- Compare the rows with the requirements in the thesis proposal, and reword or add rows to match it.
- Rows 2 and 24 were not walked through: Steam, email and Discord need keys of the real services.
- Add the number of the thesis chapter that discusses each row, once the chapters exist.

## Where to look

| What | Where |
| --- | --- |
| What each kind of test proves | [Testing strategy](testing-strategy.md) |
| The rule that each reliability test holds | [backend-reliability-tests.md](../backend-reliability-tests.md) |
| What is not built or limited | [Known limits](limits.md) |
| The two walked flows, step by step | [Run a tournament](../tutorials/run-a-tournament.md), [Import a match](../tutorials/import-a-match.md) |
