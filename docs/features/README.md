# Features

What DotaOps does, one page per part of the application.

Every page has the same shape: what the part is for, who can do what, how it works, its rules, its tables, and
where the code and tests are.

## Accounts and teams

| Page | In one line |
| --- | --- |
| [Accounts and profiles](accounts-and-profiles.md) | Sign-in, the profile, linked Steam, OpenDota and Discord accounts |
| [Teams](teams.md) | Creating a team, invitations, join requests, the roster |
| [Dashboard](dashboard.md) | The start page of a signed-in user |

## Running a tournament

Read these four in order: they follow a tournament from start to end.

| # | Page | In one line |
| --- | --- | --- |
| 1 | [Tournaments](tournaments.md) | Creating, publishing, starting and finishing; formats and staff |
| 2 | [Registration and check-in](registration-and-check-in.md) | How a team gets in, and how the organizer decides |
| 3 | [Groups and brackets](groups-and-brackets.md) | From approved teams to a schedule; how winners advance |
| 4 | [Matches and results](matches-and-results.md) | Scheduling, starting, scoring and closing a series |

## Game data

| Page | In one line |
| --- | --- |
| [Match import](match-import.md) | How a game gets from OpenDota into the database |
| [Failures and retries](match-import-failures.md) | What the import does when a step fails |
| [Sides of a linked game](match-import-sides.md) | Which team played Radiant |
| [Stored game data](match-import-data.md) | The tables an import fills |
| [Import settings](match-import-settings.md) | The variables that change the worker |
| [Hero catalog](hero-catalog.md) | Where hero, item and patch names come from |

## Statistics

| Page | In one line |
| --- | --- |
| [Public statistics](public-statistics.md) | Hero, player and team tables that need no login |
| [Game page](game-page.md) | Everything about one game, with a win probability line |
| [Player and team analytics](player-and-team-analytics.md) | What a signed-in player reads about their own games |
| [Draft simulation](draft-simulation.md) | An experimental estimate for a draft |

## Around the edges

| Page | In one line |
| --- | --- |
| [Notifications](notifications.md) | Inbox, email and Discord messages |
| [Image uploads](image-uploads.md) | Avatars, logos and banners |
| [Admin tools](admin-tools.md) | The audit log and the admin-only requests |

For how the parts are built, see [Architecture](../architecture/README.md).
For why they are built that way, see [Decisions](../decisions/README.md).
