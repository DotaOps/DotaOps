# Features

What DotaOps does, one page per part of the application.

Every page has the same shape: what the part is for, who can do what, how it works, its rules, its tables, and
where the code and tests are.

## Who uses it

| Who | What they do | Start with |
| --- | --- | --- |
| Visitor | Browses public tournaments and statistics, opens game pages, tries the draft simulation | [Public statistics](public-statistics.md) |
| Player | Signs in with email or Steam, keeps a profile, reads personal statistics, imports recent games | [Accounts and profiles](accounts-and-profiles.md) |
| Captain | Manages a team's roster, invitations and join requests, and registers the team for a tournament | [Teams](teams.md) |
| Organizer | Creates a tournament, reviews registrations, generates groups and brackets, reports results, links games | [Tournaments](tournaments.md) |
| Admin | Reads the audit log and runs maintenance requests | [Admin tools](admin-tools.md) |
| Background workers | Import games from OpenDota and deliver notifications | [Match import](match-import.md), [Notifications](notifications.md) |

## Accounts and teams

| Page | In one line |
| --- | --- |
| [Accounts and profiles](accounts-and-profiles.md) | Sign-in, the profile, linked Steam, OpenDota and Discord accounts |
| [Teams](teams.md) | Creating a team, invitations, join requests, the roster |
| [Dashboard](dashboard.md) | The start page of a signed-in user |

## Running a tournament

Read these four in order: they follow a tournament from start to end.
[A tournament from start to finish](tournament-flow.md) shows the same path in two diagrams.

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

## Models

| Page | In one line |
| --- | --- |
| [Win probability model](win-probability-model.md) | How the chance to win a played game is computed, and how good it is |
| [Draft model](draft-model.md) | How ten picked heroes become a chance to win, and why it is only an illustration |
| [How the draft model was trained](draft-model-training.md) | The data, the steps, the results and what did not work |

## Around the edges

| Page | In one line |
| --- | --- |
| [Notifications](notifications.md) | Inbox, email and Discord messages |
| [Image uploads](image-uploads.md) | Avatars, logos and banners |
| [Admin tools](admin-tools.md) | The audit log and the admin-only requests |

For how the parts are built, see [Architecture](../architecture/README.md).
For why they are built that way, see [Decisions](../decisions/README.md).
