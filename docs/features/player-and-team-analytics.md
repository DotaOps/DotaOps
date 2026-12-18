# Player and team analytics

The analytics that a signed-in player reads about their own games and their team.

> **Status:** current · **Verified:** 9 December 2026 against the code at `f24a113`

## In short

- A player sees their own games. A team member sees the team's tournament games.
- The page is `/analitika`.
- Organizer accounts get no personal or team analytics.

## What a player can read

| View | Endpoint | Answers |
| --- | --- | --- |
| Summary | `GET /api/me/analytics`, `/snapshot` | How have I played overall? |
| Heroes | `GET /api/me/analytics/heroes/v2` | Which heroes do I play, and how well? |
| Hero mastery | `GET /api/me/analytics/heroes/{heroId}/mastery` | The detail of one hero |
| Form and progress | `GET /api/me/analytics/form`, `/progress` | Recent form, and change over time |
| Benchmarks | `GET /api/me/analytics/benchmarks` | How do I compare with other players of the same hero? |
| Insights | `GET /api/me/analytics/insights/v2` | What stands out in my games? |
| Game page | `GET /api/me/analytics/games/{dotaMatchId}` | What happened in one of my games? ([own-game-api.md](../reference/own-game-api.md)) |

## What a team member can read

| View | Endpoint |
| --- | --- |
| Team analytics | `GET /api/teams/{teamId}/analytics` |
| Team benchmarks | `GET /api/teams/{teamId}/benchmarks` |
| Team insights | `GET /api/teams/{teamId}/insights` |
| Compare two teams or two players | `GET /api/analytics/compare/teams`, `/compare/players` |

## Which games count

| View | Games |
| --- | --- |
| Personal summary, form, Heroes and Insights | The player's tournament games, detailed imports and [full personal history](match-import.md#personal-history) |
| Team | The team's tournament games only |

## Rules

- **Access.** A member sees all of the team's tournament games. An admin must choose a tournament and sees the
  team only there. Anyone else gets `403`.
- **Two cohorts, never mixed.** Personal benchmarks compare with all players of the same hero, as OpenDota computed
  it. Team benchmarks compare with DotaOps players at the same position.
- **Insights are rules, not a model.** Each insight comes from a fixed rule and states its confidence.

## Where to look

| What | Where |
| --- | --- |
| Code | `analytics/service/PersonalAnalyticsService.java`, `TeamAnalyticsService.java`, `HeroAnalyticsService.java`, `BenchmarkService.java`, `InsightFeedService.java`, `AnalyticsComparisonService.java` |
| Insight rules | `analytics/insight/` |
| Contracts | [personal-analytics-snapshot-api.md](../reference/personal-analytics-snapshot-api.md), [own-game-api.md](../reference/own-game-api.md), [team-analytics-api.md](../reference/team-analytics-api.md), [hero-analytics-v2.md](../reference/hero-analytics-v2.md), [analytics-benchmarks.md](../reference/analytics-benchmarks.md), [insights.md](../reference/insights.md) |
| Older contract of all analytics endpoints | [backend-analytics-api.md](../reference/backend-analytics-api.md) (in Slovenian) |
| Tests | `PersonalAnalyticsIntegrationTest`, `TeamAnalyticsIntegrationTest`, `BenchmarkIntegrationTest`, `InsightFeedIntegrationTest`, `AnalyticsComparisonIntegrationTest` |

Related: [Public statistics](public-statistics.md),
[Analytics read live SQL](../decisions/0002-analytics-on-live-sql.md).

Why it is built this way: [inferred positions](../decisions/0025-inferred-positions.md) · [two benchmark cohorts](../decisions/0026-two-benchmark-cohorts.md).
