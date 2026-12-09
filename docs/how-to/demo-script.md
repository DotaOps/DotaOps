# Demo script (defense)

A walk through DotaOps on the hosted demo in about 12 minutes. It starts logged out, because the public analytics are
the part anyone can open, then signs in as the organizer and as the PLAYER. The setup and the day-before checks are in
[hosted-demo.md](hosted-demo.md) (section 7). Every id and address below is the same on the hosted demo and on a local
replay, because the load is deterministic.

## Before you start

- The hosted project is awake, and `.\scripts\hosted-demo.ps1 -Action Check` passed the day before.
- Two browser windows: a private window (logged out) and a normal one, already signed in to Steam.
- The organizer password is in your password manager. Never type it with the projector on.
- Fallback: the local stack with the same replay (`tools/replay/README.md`). It shows the same pages and numbers.

## 1. Logged out: public analytics (6 minutes)

Use the private window, so the audience sees what any visitor sees.

1. **Tournaments.** Open the home page, then Tournaments, then **The International 2026**
   (`/turnirji/the-international-2026`).
   - Point at the bracket and the series rows. Each finished series links its games ("G1 G2 G3").
   - Say: "The data is the 2026 pro season from OpenDota, replayed into DotaOps: 8 events, 427 series, 905 games."
2. **Stats tables.** Open **Stats** (`/stats`).
   - Heroes tab: sort by win rate, then set the tournament filter to The International 2026. The URL keeps the
     filters, so the link can be shared.
   - Players and Teams tabs: the same filters. Point at the colors: green is better within the loaded rows, and
     fewer deaths counts as better.
   - Mention that the tables never scroll sideways: on a narrow screen, columns drop out instead.
3. **A game.** Open the Matches tab, filter by The International 2026, and open the grand final's **game 5**,
   Team Spirit against TEAM VISION (`/stats/matches/8960991322`, 64 minutes).
   - Header and series strip: the final went to five games.
   - Draft and scoreboard, with final items.
   - **Timeline.** The gold and XP lead, kill and objective markers, and teamfight bands. Under it is the **win
     chance** line. Point at TEAM VISION (Radiant) at 60–69 % from minute 12 to 28, the swing to 40 % at minute 30, VISION back at
     64 % at minute 37, then Team Spirit taking over (VISION at 18 % by minute 45).
   - Say clearly: "This line is our own model, not a Valve or OpenDota value: a logistic regression on gold, XP,
     towers, barracks and Aegis. Validated on events it had not seen, its Brier score is 0.178, against 0.25 for a
     coin flip."
   - Laning cards (minute 10 per lane, with a verdict) and Builds (purchases and skill order).
4. **A comeback, honestly.** Open `/stats/matches/8944611964` (TI 2026 group stage, Iron Wing against Team Falcons,
   68 minutes). Iron Wing won after the line gave them about 1 % at minute 44, and it still gave them only 37 % at
   the end. The model estimates from the leads; it does not know how the game ends.
5. **Detail pages.** From the game page, click a player (for example Yatoro), then his team, then a hero.
   - The player page shows his record, teams as played, hero pool, positions and games.
   - The team page (Team Spirit, `/stats/teams/team-spirit`) marks the latest lineup and lists earlier players.
   - The hero page shows its record by position and the players and teams that play it.
   - A link from a filtered table carries the tournament into the page's scope.
6. **What stays private.** Open `/stats/matches/1`: a real 404. A game of a private or draft tournament answers the
   same way, so its existence is not revealed. Standalone imports of players are never public.

## 2. Organizer (3 minutes)

> [!WARNING]
> This section was written before 6 December 2026. Since then, only players and admins can open analytics
> (`SecurityConfig`), so an organizer account cannot follow these steps. The section needs a new walk-through.

Sign in as the organizer in the normal window.

1. Organizer analytics lists the 8 events.
2. **Team analytics**: Team Liquid at The International 2026 shows 21 games (11–10), 5–3 in series, and Ace and
   Nisha as former players. Each series shows links to its public games.
3. Compare two players or two teams, and open a game from the match history.

## 3. PLAYER (2 minutes)

Switch to the PLAYER account (Steam login).

1. The personal analytics page: recent games, heroes, benchmarks against the pro cohort.
2. **Import my recent matches**: the games are queued and become ready as the import worker processes them. A recent
   game may wait for OpenDota to parse it.

## 4. How we know the numbers are right (1 minute)

One slide, from [analytics-validation-results.md](../evidence/analytics-validation-results.md):

- Independent Python scripts recompute every public value from the raw OpenDota cache and compare it with the API:
  the tables, every game page (2.4 million values) and every hero, player and team page. All of them match.
- The win probability line is scored again in Python from the cache: 40,725 of 40,725 minutes match exactly.
- Latency of the public endpoints, measured locally and on the hosted demo.
- The model's cross-validated table against three baselines
  ([analytics-win-probability.md](../reference/analytics-win-probability.md)).

## If something goes wrong

| Problem | Do this |
| --- | --- |
| The hosted project is paused or slow | Switch to the local stack; the pages and numbers are the same. |
| A page shows an error | Reload once. A cold backend answers the first request slowly. |
| The Steam login fails | Show the PLAYER part on the local stack, or skip it. Personal analytics are optional for the demo. |
