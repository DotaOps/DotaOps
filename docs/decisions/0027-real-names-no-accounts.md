# 27. Professional players appear under their real handles, without accounts

> **Status:** accepted · **Decided:** 4 December 2026 · **Recorded:** 9 December 2026

## Context

The dataset is a [replayed professional season](0016-replayed-season-as-dataset.md). Its games, teams and player
handles are public on OpenDota. The project's release rules say which data a demo may hold, and they had to be
amended before real people could be shown.

## Decision

- The hosted demo shows the real handles of the players and the real names of the teams.
- A professional player gets a profile but **no sign-in account**. Nobody can sign in as them.
- Everything the replay loads is written by one profile, `replay-bot`, so the audit log shows what a machine
  loaded.
- Steam and OpenDota **account ids are not shown**, in the interface or in the public API.
- The demo holds nothing else about people, except the games that a signed-in user chose to import.

## Alternatives

| Option | Why not |
| --- | --- |
| Invented names for real games | Game pages are addressed by the public Dota match id, so the names are one lookup away; the numbers could no longer be compared with public sources |
| Generated games | See [decision 16](0016-replayed-season-as-dataset.md) |
| Sign-in accounts for the professional players | Accounts for people who never asked for one |

## Consequences

- A reader can check any number against OpenDota.
- The published thesis and the demo contain the handles of real people. The release rules were amended to allow
  exactly this and nothing more.
- The hosted demo has no account whose password is in the repository.

## Evidence

| What | Where |
| --- | --- |
| The rule | [release-baseline.md](../archive/release-baseline.md), section 9.1 (in Slovenian) |
| Code | `replay/ReplayLoader.java`, `PublicProfileResponse` |
| Tests | `ProfileControllerTest` (`getProfileByIdWorksWithoutJwtAndHidesAccountIds`), `ReplayLoaderIntegrationTest` |
| The plans | [analytics-data-plan.md](../plans/analytics-data-plan.md), decisions 4 and 8; [public-analytics-plan.md](../plans/public-analytics-plan.md), decision 6 |
