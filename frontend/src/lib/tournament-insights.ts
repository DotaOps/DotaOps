import type { TournamentAnalytics, TournamentHeroMeta, TournamentTeamRecord } from "./public-tournament-analytics-data";
import { stageSplitLabel } from "./public-tournament-analytics-model.ts";

const HERO_LIMIT = 5;
const MIN_TEAM_IMPORTS = 5;

/** Win rates use decided picks. A missing result is neither a loss nor a ban. */
function draftLeaders(data: TournamentAnalytics) {
  const { gamesImported, gamesWithDraft } = data.coverage;
  const named = data.heroes.filter((row) => row.hero?.name);
  const picked = named.filter((row) => row.picks > 0 && row.picks <= gamesImported);
  const byCount = (field: "picks" | "bans") => (a: TournamentHeroMeta, b: TournamentHeroMeta) =>
    b[field] - a[field] || (a.hero?.name ?? "").localeCompare(b.hero?.name ?? "", "en");
  const picks = picked.filter((row) => row.wins + row.losses > 0 && row.wins + row.losses <= row.picks)
    .sort(byCount("picks")).slice(0, HERO_LIMIT);
  const bans = named.filter((row) => row.bans > 0 && row.bans <= gamesWithDraft)
    .sort(byCount("bans")).slice(0, HERO_LIMIT);
  return {
    pool: picked.length,
    singlePicks: picked.filter((row) => row.picks === 1).length,
    picks: gamesImported >= 2 ? picks : [],
    bans: gamesWithDraft >= 2 ? bans : [],
    drafts: gamesWithDraft
  };
}

function sideResults(data: TournamentAnalytics) {
  const { radiantWins, direWins } = data.sides;
  const decided = radiantWins + direWins;
  if (!decided || decided > data.coverage.gamesImported) {
    return null;
  }
  const stages = data.stages.filter((stage) => {
    const wins = stage.radiantWins + stage.direWins;
    return wins > 0 && wins <= stage.gamesImported;
  }).map((stage) => ({
    key: JSON.stringify([stage.stage, stage.groupId]),
    label: stageSplitLabel(stage),
    radiantWins: stage.radiantWins,
    direWins: stage.direWins
  }));
  return {
    radiantWins, direWins,
    margin: Math.abs(radiantWins - direWins),
    stages: stages.length > 1 ? stages : []
  };
}

function gameLength(teams: TournamentTeamRecord[]) {
  const timed = teams.flatMap(({ team, importedGames, avgDurationSeconds }) => {
    if (!team?.name || importedGames < MIN_TEAM_IMPORTS || !avgDurationSeconds || avgDurationSeconds < 0) {
      return [];
    }
    return [{ name: team.name, seconds: avgDurationSeconds }];
  }).sort((a, b) => a.seconds - b.seconds || a.name.localeCompare(b.name, "en"));
  const first = timed[0];
  const last = timed.at(-1);
  return last && last.seconds > first.seconds
    ? { first, last, gap: last.seconds - first.seconds, minimum: MIN_TEAM_IMPORTS }
    : null;
}

/** Tournament game results can be recorded before replay imports. Series counts ignore the hero filter. */
function gameLeaders(teams: TournamentTeamRecord[]) {
  const records = teams.flatMap(({ team, wins, losses }) =>
    team?.name && wins > losses ? [{ name: team.name, wins, losses, margin: wins - losses }] : []);
  const best = records.reduce((max, row) => Math.max(max, row.margin), 0);
  return records.filter((row) => row.margin === best);
}

/** Observations only. The existing insights endpoint alone supplies confidence-rated cards. */
export function tournamentHighlights(data: TournamentAnalytics) {
  const draft = draftLeaders(data);
  const sides = sideResults(data);
  const pace = gameLength(data.teams);
  const leaders = gameLeaders(data.teams);
  if (!draft.pool && !draft.bans.length && !sides && !pace && !leaders.length) {
    return null;
  }
  return { draft, sides, pace, leaders };
}

export type TournamentHighlights = NonNullable<ReturnType<typeof tournamentHighlights>>;
