# Insight feed (35. Implementiraj confidence-aware Insight Feed)

An insight is a short sentence about one difference in the numbers, for example "You won 11 of your last 15 games
(73%), compared with 40% in the 15 games before them." The feed shows only differences that pass the confidence check
below. It says what differs, never why. Every insight carries the evidence behind it: the metric, the value and its
baseline, the difference, the time window, the sample, the coverage, the scope and the confidence.

The principles are in [analytics-source-and-scope.md](analytics-source-and-scope.md) §20.1. The confidence method is
summarised in [analytics-metric-dictionary.md](analytics-metric-dictionary.md) ("Insight confidence"). This file is
the full contract.

## 1. Routes and access

| Route | Who | Games | Filters |
| --- | --- | --- | --- |
| `GET /api/me/analytics/insights/v2` | `PLAYER` | The player's tournament games, standalone games and [personal history](../features/match-import.md#personal-history), counting each game once | `from`, `to`, `teamId`, `tournamentId` (snake case also accepted). A team or tournament filter drops the standalone games |
| `GET /api/teams/{teamId}/insights` | `PLAYER`, `ADMIN` | Tournament games of the team (application-linked), the same as Team Analytics V1 | `from`, `to`, `tournamentId` |
| `GET /api/public/tournaments/{tournamentId}/insights` | public | Imported games of a public tournament, the same sample as the tournament's Analytics tab | `stage`, `groupId`, `teamId`, `heroId`, `from`, `to` |
| `GET /api/public/matches/{matchId}/insights` | public | Imported games of one series of a public tournament | none |

Access is the same as the analytics each feed comes from, and uses the same code:

- **Personal**: only the signed-in player's own rows. Another role gets `403`.
- **Team**: `TeamAnalyticsService.authorize`. A member of the team sees all its tournament games. An admin must pick
  a tournament and sees the team only there. Anyone else gets `403`. An unknown team is `404`.
- **Tournament and series**: public tournaments only. A draft or private tournament, or a series in one, is `404`,
  the same answer as for one that does not exist, so the feed does not reveal that it exists. Both send
  `Cache-Control: public, max-age=60`.

Application-scoped feeds (team, tournament, series) count only games linked to a tournament match. Standalone games
count only in the personal feed, and the feed says how many there are (`population.standaloneGames`,
`sample.standaloneGames`).

## 2. Response

```json
{
  "asOf": "2026-12-08T12:00:00Z",
  "ruleSet": "insights-v1",
  "confidenceMethod": "confidence-v1",
  "scope": { "type": "PERSONAL", "id": "…", "name": "…", "access": "self", "linkage": "profile-linked", "filters": { … } },
  "population": { "games": 42, "standaloneGames": 3, "excludedGames": 2, "firstPlayedAt": "…", "lastPlayedAt": "…" },
  "insights": [ … ],
  "withheld": [ … ],
  "notEvaluated": [ … ]
}
```

- `population` is the games the rules read. `excludedGames` were in scope but left out: no result or no played time
  (personal), no result or fewer than ten player rows (team), not imported (tournament and series).
- `insights[]`, at most 10 in all and 3 per rule:
  - `rule {id, version}`, `statement`, `direction` (`HIGHER`, `LOWER`), `subject {type, id, name, slug, iconUrl}`;
  - `metric {key, label, unit}`, `value`, `baseline {label, value, games, from, to}`, `delta`;
  - `window {from, to}`, `sample {games, baselineGames, minimum, full, standaloneGames}`,
    `coverage {gamesWithValue, gamesInScope, ratio}`;
  - `confidence {level, score, sampleFactor, completenessFactor, stabilityFactor, z, requiredZ, comparisons, test}`;
  - `link {target, id, slug}`: where the numbers are (section 6).
  - Win rates are in percent (`unit: percent`, `delta` in percentage points).
- `withheld[]`, at most 20: comparisons that showed a difference but failed a gate. Each has the rule, subject,
  metric, `reason`, sample, coverage, `|z|`, the required z and the score. It has no values and no direction, so a
  held-back comparison cannot be read as a weaker claim.
- `notEvaluated[]`: rules that could not run, with `reason` (`NOT_ENOUGH_GAMES`, `NO_ELIGIBLE_SUBJECT`), a sentence,
  the games there were and the minimum.

The same games and the same rule set give the same feed: no randomness, a fixed order (level, score, metric
priority, `|z|`, id) and values rounded half-up (score and factors to 3 decimals, z to 2).

### Personal results

The personal feed includes `personalStats` for the same filtered games, even if `insights` is empty.
These are observed results. They carry no confidence label. The latest outcomes run newest first, and
the current streak and longest run of wins count only dated games. Recent and previous form use the
same equal windows as the recent-form rule. Below ten dated games, recent form uses all dated games and
there is no previous window. KDA here is the mean of individual game ratios. Missing economy stats
are excluded from averages. The overview's overall KDA still uses total kills, assists and deaths.

The three most played catalog heroes are ordered by games and then hero ID. Duration records only count
positive known durations. Each record gives the number of games and wins. Team and public feeds omit
`personalStats`.

`personalStats.heroComparisons` contains one row per eligible hero, ordered by games and then hero ID.
The hero and the other known heroes must each have at least five games. Each row gives both sample
sizes, win rates as percentages and mean per-game KDA. A hero's own games never enter that hero's
baseline. The numbers come from the same calculations as the confidence checks, before ranking or
limiting the cards. The limits on `insights` and `withheld` do not restrict these records.

### Performance over time

`personalStats.progress` and each `mostPlayed[].progress` contain two series ordered oldest first.
Both use games with a known date after applying the player's filters.

- **Match groups** divides the games into consecutive, non-overlapping groups. The group count is
  the number of games divided by five, rounded down and limited to 1–12 for a nonempty series.
  The oldest groups get any extra games. With 253 games the first group contains 22 and the other
  eleven contain 21 each.
- **By month** shows up to the latest 24 active calendar months in UTC for the selected series.
  Months without games are omitted. Points are evenly spaced in both views.

Each period returns its first and last game dates, wins and games. Deaths and kills plus assists
are normalized per ten minutes, last hits per minute. Rates require a positive duration. Those rates,
GPM, XPM and KDA are per-game means with separate sample sizes. Missing readings leave gaps.
The chart average weights each period by the number of games measured for the chosen metric.
Selecting a point shows its change since the preceding group or active month when both have
measurements. Win rate differences use percentage points.
Chart segments show improvements in green, declines in red and unchanged values in grey.
For deaths per ten minutes a decrease counts as an improvement. The selected point also shows
the signed change. Missing values break the line. Metrics without readings in the selected series
are hidden. The chart falls back to win rate when a selected metric is unavailable.

Practice suggestions compare the last two match groups even in the monthly view. Each metric requires
at least five observations and 60% coverage in each group. The UI highlights the largest improvement
and decline in deaths, kills plus assists, last hits, GPM or XPM. Fewer deaths count as improvement.
Changes smaller than 5% of the larger value are treated as steady for display. If all changes are
small, one steady result is shown. These prompts are ideas for reviewing play. Only the rules below
produce confidence labels.

## 3. Rules

The personal feed uses `insights-v2`, which adds the duration rule. Other scopes retain `insights-v1`.

Each rule has an id and a version. A change to a rule's games, metrics or thresholds gets a new version, and a change
to the gates or factors gets a new confidence method.

| Rule | Compares | Metrics and minimum difference | Sample (minimum, full) | Comparisons k |
| --- | --- | --- | --- | --- |
| `personal.recent-form` v1 | The last w games against the w before them, w = min(15, half the games), at least 5 | win rate 15 pp, KDA 0.5, GPM 40, XPM 40, deaths 1.0 | 5, 15 | 5 |
| `personal.hero-vs-rest` v1 | One hero against the player's other heroes; heroes with 5+ games and 5+ games on others | win rate 15 pp, KDA 1.0 | 5, 15 | 2 × eligible heroes |
| `personal.duration-split` v1 | Games lasting at least 40 minutes against shorter games | win rate 15 pp | 5, 15 | 1 |
| `team.recent-form` v1 | The team's last w games against the w before them, as above | win rate 15 pp, team kills and team deaths per game 4 | 5, 15 | 3 |
| `team.duration-split` v1 | Games of 40 minutes or longer against shorter games, 5 of each | win rate 15 pp | 5, 15 | 1 |
| `tournament.side-balance` v1 | The leading side's win rate against an even 50% | win rate 8 pp | 10, 40 | 1 |
| `tournament.hero-win-rate` v1 | Each hero picked in 5+ decided games against an even 50% | win rate 20 pp | 5, 20 | eligible heroes |
| `match.economy-gap` v1 | The two teams' combined GPM in the same games (paired) | 300 GPM | 3, 5 | 1 |
| `match.player-standout` v1 | A linked player's KDA against the other players in the same games; 3+ games | KDA 2.0, higher only | 3, 5 | eligible players |

A difference smaller than the rule's minimum produces nothing, not even a held-back entry.

## 4. Confidence method (`confidence-v1`)

Each comparison passes four gates in order. The first one it fails becomes its `reason` in `withheld`.

1. **Sample**: the smaller side has fewer games than the rule's minimum → `SAMPLE_TOO_SMALL`.
2. **Completeness**: coverage = games with the value / games in scope. Below 0.6 → `COVERAGE_TOO_LOW`.
3. **Stability**: |z| below the required z → `DIFFERENCE_NOT_STABLE`. The required z is Bonferroni-corrected for the
   k comparisons the rule makes on the same games: z = Φ⁻¹(1 − 0.10 / 2k), so the whole rule has at most a 10% chance
   of one false alarm. k = 1 needs 1.64, k = 5 needs 2.33, 70 heroes need 3.2.
4. **Score**: score = sample factor × completeness × stability factor, where
   - sample factor = min(1, games / full);
   - completeness = coverage;
   - stability factor = clamp(0.5 + 0.5 × (|z| − required z), 0, 1): 0.5 at the required z, 1 one unit above.

   Score ≥ 0.75 is `HIGH`, ≥ 0.45 is `MEDIUM`, lower is `LOW_CONFIDENCE` and held back.

The z comes from the test that fits the metric (`confidence.test`):

| Test | Used for |
| --- | --- |
| `two-proportion` | win rates of two groups (pooled normal approximation) |
| `one-proportion` | a win rate against 50% |
| `welch` | means of two groups (KDA, GPM, XPM, deaths, team kills and deaths) |
| `paired-mean` | the economy gap, the same games for both teams |

t statistics are turned into the z with the same two-sided p-value (Student's t through the regularized incomplete
beta), so a small sample needs a larger t. |z| is capped at 10.

A small or incomplete sample therefore never gives a confident sentence: it is held back or not evaluated, and the
feed says which.

## 5. Wording

Statements say what was measured and in which games: "won", "averaged", "earned", "compared with". They never say
"because", "due to", "led to", "helps", "better", "worse", "should" or similar. `InsightFixtures.CAUSAL` holds the
list, and every rule test checks each statement and each "not checked" sentence against it. The V1 personal insights
(`/api/me/analytics/insights`) also lost their one causal phrase ("You perform better with …" became "Higher KDA on
…").

## 6. Frontend

`components/insights/insight-feed.tsx` renders one feed in four places:

| Place | Panel | The insight's link |
| --- | --- | --- |
| `/analitika?tab=insights` | `PersonalInsightsPanel`, with the page's range, team and tournament filters | `/analitika` or the hero in the Heroes tab |
| Team Analytics (Team tab, organizer view) | `TeamInsightsPanel`, above the team numbers | `#team-analytics` |
| Tournament Analytics tab | `TournamentInsightsPanel`, with the tab's filters | `#td-an-overview` or the public hero page |
| `/stats/series/{matchId}` | `SeriesInsightsPanel` | `#teams` or `#players` |

Each card shows the rule, the confidence level, the statement, the value against the baseline, the difference, the
sample and the period, and opens "How sure is this?" with a plain-language note on the stability check, the coverage
and the games needed. The personal tab shows measured results for recent form, games by duration and
eligible heroes alongside the progress chart. Only confirmed comparisons receive confidence labels.
The overview summary stays on Me. The personal and tournament tabs omit rule diagnostics. Team and
series panels keep the rules not checked yet and a closed "Unconfirmed comparisons" list. All feeds keep
the rule set, confidence method and diagnostics in their API responses. The paths,
texts and parsing are in `lib/insight-model.ts`, `lib/insight-parse.ts` and `lib/insight-data.ts`, tested in
`lib/insights.test.ts`.

### Tournament results

The public tournament panel combines the filtered analytics response with any confirmed comparisons
from the tournament insights endpoint. The observations below carry no confidence label. The panel
disappears if neither source has a result, and while the selected filters are changing. A failed
confidence request leaves the measured results available.

- The hero pool counts named heroes picked at least once. The draft chart ranks up to five heroes
  by picks with known results or by bans, with alphabetical ties. The win rate uses wins and losses
  only. The ban share uses games with a recorded draft. Each view needs at least two games in its
  respective sample.
- Side balance uses games with a known winning side and shows separate stages or groups when more
  than one has results. The percentages are Radiant wins divided by decided games in the row.
- The game differential is wins minus losses on recorded games, including games awaiting import.
  All teams tied for the largest positive difference appear. The duration gap compares the shortest
  and longest team averages among teams with five or more imported games and a known average.

## 7. What the 2026 replay shows

On the replayed pro season the method is strict on purpose. With about 70 heroes per tournament the hero rule needs
|z| ≈ 3.2, which few heroes reach in 5–30 picks, so tournament feeds are mostly empty with the hero comparisons held
back. Series feeds have at most a few player standouts, and the economy gap rarely passes with 3–5 games. Personal
and team feeds depend on how many games a player or team has.

## 8. Tests

- `InsightStatisticsTest`: the tests against known values, the t-to-z conversion and the caps.
- `InsightEngineTest`: each gate and threshold, the levels, the caps and order, and that the same input gives the
  same feed.
- `PersonalInsightRulesTest`, `ScopeInsightRulesTest`: signals, missing data, small samples and wording per rule.
- `InsightFeedServiceTest`: roles, scope and the populations.
- `InsightFeedIntegrationTest`: the four routes on Postgres: standalone games and a tournament filter, member,
  outsider and admin on a team, a public tournament with its cache header, and `404` for a private one.
