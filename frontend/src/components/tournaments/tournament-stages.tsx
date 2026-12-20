"use client";

import { useSearchParams } from "next/navigation";
import { useEffect, useMemo, useState } from "react";

import { rowNavigation } from "@/components/ui/row-navigation";
import { BracketMatchCard, BracketView, GroupPlaces, MatchesView, StandingsView } from "@/components/tournaments/tournament-views";
import { replaceTournamentView } from "@/lib/organizer-links";
import { getPublicTournamentBracket, type BracketMatch, type TournamentBracket } from "@/lib/tournament-bracket-data";
import type { TournamentMatch } from "@/lib/tournament-match-data";
import type { GroupStanding, PublicTournamentGroup } from "@/lib/tournament-group-data";
import {
  bracketParts,
  defaultStage,
  playoffTeamIds,
  roundNameInGroup,
  stageLabel,
  swissRounds,
  type TournamentStage
} from "@/lib/tournament-stages";
import { classNames } from "@/lib/utils";

type StageBracket =
  | { status: "loading" }
  | { status: "error"; message: string }
  | { status: "ready"; bracket: Pick<TournamentBracket, "matches"> };

/** A stage needs its matches with their slots (the bracket endpoint) unless it is only round-robin groups. */
function needsMatches(stage: TournamentStage) {
  return stage.kind === "bracket" || stage.groups.some((group) => group.format !== "round_robin");
}

function sameId(left: string | null, right: string) {
  return left?.toLowerCase() === right.toLowerCase();
}

/**
 * The bracket tab: one view per stage, in the order the stages were played, each drawn the way it was played. Round
 * robin groups show their standings, GSL groups their small brackets, a Swiss stage its rounds by record, and an
 * elimination stage its bracket. The playoffs bracket comes from the page (and its live refresh); other stages load
 * when they are opened.
 */
export function StagesView({
  bracket,
  matches,
  refreshKey,
  stages,
  standings,
  teamSlugs,
  tournamentId
}: Readonly<{
  /** The playoffs bracket the page loaded; `null` when it has none or it couldn't be loaded. */
  bracket: TournamentBracket | null;
  matches: TournamentMatch[];
  /** Changes when the page refreshes, so an open stage loads again. */
  refreshKey: number;
  stages: TournamentStage[];
  standings: GroupStanding[];
  teamSlugs?: ReadonlyMap<string, string | null>;
  tournamentId: string;
}>) {
  const chosen = useSearchParams().get("stage");
  const active = stages.find((stage) => stage.name === chosen) ?? defaultStage(stages);
  const fromPage = active && bracket?.stageName === active.name && bracket.matches.length > 0 ? bracket : null;
  const activeName = active?.name ?? null;
  const loadKey = active && needsMatches(active) && !fromPage ? `${active.name}|${refreshKey}` : null;
  const [loaded, setLoaded] = useState<{ key: string; value: StageBracket } | null>(null);

  useEffect(() => {
    if (!loadKey || !activeName) {
      return;
    }

    let current = true;
    getPublicTournamentBracket(tournamentId, activeName)
      .then((value) => {
        if (current) setLoaded({ key: loadKey, value: { bracket: value, status: "ready" } });
      })
      .catch((error: unknown) => {
        if (current) {
          setLoaded({
            key: loadKey,
            value: { message: error instanceof Error ? error.message : "The stage couldn't be loaded.", status: "error" }
          });
        }
      });

    return () => {
      current = false;
    };
  }, [activeName, loadKey, tournamentId]);

  if (!active) {
    return null;
  }

  let stageBracket: StageBracket = { status: "loading" };
  if (fromPage) {
    stageBracket = { bracket: fromPage, status: "ready" };
  } else if (loadKey && loaded?.key === loadKey) {
    stageBracket = loaded.value;
  } else if (loaded?.key.startsWith(`${active.name}|`) && loaded.value.status === "ready") {
    // A refresh is loading; keep showing the stage as it was.
    stageBracket = loaded.value;
  }

  return (
    <div className="ui-stack">
      {stages.length > 1 ? (
        <fieldset aria-label="Stages" className="tl-filters tl-stage-picker">
          {stages.map((stage) => (
            <button
              aria-pressed={stage.name === active.name}
              className={classNames("tl-filter", stage.name === active.name && "is-active")}
              key={stage.name}
              onClick={() => replaceTournamentView({ stage: stage.name, view: "bracket" })}
              type="button"
            >
              {stageLabel(stage.name)}
            </button>
          ))}
        </fieldset>
      ) : null}
      <StageContent key={active.name} schedule={matches} stage={active} stageBracket={stageBracket} standings={standings} teamSlugs={teamSlugs} />
    </div>
  );
}

function StageContent({
  schedule,
  stage,
  stageBracket,
  standings,
  teamSlugs
}: Readonly<{
  schedule: TournamentMatch[];
  stage: TournamentStage;
  stageBracket: StageBracket;
  standings: GroupStanding[];
  teamSlugs?: ReadonlyMap<string, string | null>;
}>) {
  const label = stageLabel(stage.name);

  if (needsMatches(stage) && stageBracket.status !== "ready") {
    return stageBracket.status === "error" ? (
      <p className="ui-alert ui-alert-error">{label} couldn&apos;t be loaded: {stageBracket.message}</p>
    ) : (
      <p className="ui-muted">Loading {label.toLowerCase()}…</p>
    );
  }

  const matches = stageBracket.status === "ready" ? stageBracket.bracket.matches : [];

  if (stage.kind === "bracket") {
    const parts = bracketParts(matches);
    return parts.length > 1 ? (
      <div className="td-stage-columns">
        {parts.map((part) => (
          <BracketView bracket={part} key={part.roundName ?? ""} label={`${label}: ${part.roundName ?? "other series"}`} />
        ))}
      </div>
    ) : (
      <div className="ui-stack">
        {matches.some((match) => match.groupId) ? <GroupPlaces matches={matches} /> : null}
        <BracketView bracket={{ matches }} label={`${label} bracket`} />
      </div>
    );
  }

  return <StageGroups stage={stage} schedule={schedule} series={matches} standings={standings} teamSlugs={teamSlugs} />;
}

function StageGroups({ stage, series, schedule, standings, teamSlugs }: Readonly<{
  stage: TournamentStage;
  series: BracketMatch[];
  schedule: TournamentMatch[];
  standings: GroupStanding[];
  teamSlugs?: ReadonlyMap<string, string | null>;
}>) {
  const [picked, setPicked] = useState<string | null>(null);
  const selected = stage.groups.find((group) => group.groupId === picked);
  const groups = selected ? [selected] : stage.groups;
  const playoffTeams = useMemo(() => playoffTeamIds(schedule), [schedule]);
  const pools = useMemo(() => {
    const byGroup = new Map<string, TournamentMatch[]>();
    for (const match of schedule) {
      if (!match.groupId || match.stageName !== stage.name) continue;
      const id = match.groupId.toLowerCase();
      const rows = byGroup.get(id);
      if (rows) rows.push(match);
      else byGroup.set(id, [match]);
    }
    return byGroup;
  }, [schedule, stage.name]);

  return (
    <div className="ui-stack">
      {stage.groups.length > 1 && (
        <fieldset className="tl-filters tl-stage-picker" aria-label="Select group">
          <button type="button" className={classNames("tl-filter", !selected && "is-active")}
            aria-pressed={!selected} onClick={() => setPicked(null)}>All groups</button>
          {stage.groups.map((group) => (
            <button type="button" className={classNames("tl-filter", selected === group && "is-active")}
              key={group.groupId} aria-pressed={selected === group} onClick={() => setPicked(group.groupId)}>
              {group.groupName}
            </button>
          ))}
        </fieldset>
      )}
      {groups.some((group) => group.format === "gsl") && (
        <div className="td-stage-groups">
          {groups.filter((group) => group.format === "gsl").map((group) => (
            <GslGroup group={group} key={group.groupId} matches={series} />
          ))}
        </div>
      )}
      {groups.filter((group) => group.format === "swiss").map((group) => (
        <section aria-label={group.groupName} className="ui-stack" key={group.groupId}>
          <SwissView label={`${group.groupName} rounds`} matches={series.filter((match) => sameId(match.groupId, group.groupId))} />
          <StandingsView groups={[group]} standings={standings} teamSlugs={teamSlugs} playoffTeams={playoffTeams} />
        </section>
      ))}
      {groups.filter((group) => group.format === "round_robin").map((group) => {
        const games = pools.get(group.groupId.toLowerCase()) ?? [];
        return (
          <section className="ui-section" key={group.groupId} aria-label={group.groupName}>
            <StandingsView groups={[group]} standings={standings} teamSlugs={teamSlugs} playoffTeams={playoffTeams} />
            {games.length > 0 && (
              <details className="td-pool-series" open={groups.length === 1}>
                <summary>{group.groupName} · Round robin · {games.length} series</summary>
                <MatchesView matches={games} />
              </details>
            )}
          </section>
        );
      })}
    </div>
  );
}

/** A GSL group as its small double-elimination bracket: opening and winners' match above, elimination and decider below. */
function GslGroup({ group, matches }: Readonly<{ group: PublicTournamentGroup; matches: BracketMatch[] }>) {
  const inGroup = matches
    .filter((match) => sameId(match.groupId, group.groupId))
    .map((match) => ({ ...match, roundName: roundNameInGroup(match.roundName, group.groupName) }));

  return (
    <section className="ui-card td-stage-group">
      <h3 className="td-group-title">{group.groupName}</h3>
      <div className="td-stage-group-body">
        <BracketView bracket={{ matches: inGroup }} label={`${group.groupName} bracket`} />
      </div>
    </section>
  );
}

function recordLabel(record: { losses: number; wins: number } | null) {
  return record ? `${record.wins}-${record.losses}` : "Other";
}

/** A Swiss stage: a column per round, each split into pools of teams with the same record (best first). */
function SwissView({ label, matches }: Readonly<{ label: string; matches: BracketMatch[] }>) {
  const rounds = useMemo(() => swissRounds(matches), [matches]);

  return (
    <div className="td-bracket">
      <section aria-label={label} className="td-swiss">
        {rounds.map((round) => (
          <div className="td-swiss-round" key={round.roundNumber}>
            <h3 className="ui-label td-swiss-title">Round {round.roundNumber}</h3>
            {round.pools.map((pool) => (
              <div className="td-swiss-pool" key={recordLabel(pool.record)}>
                <h4 className="td-swiss-record" title={pool.record ? "Wins-losses before this round" : undefined}>
                  {recordLabel(pool.record)}
                </h4>
                {pool.matches.map((match) => (
                  <article
                    aria-label={`Round ${round.roundNumber}, ${recordLabel(pool.record)}: ${match.slots
                      .slice(0, 2)
                      .map((slot) => slot.label)
                      .join(" vs ")}`}
                    {...rowNavigation}
                    className="td-bmatch td-swiss-match"
                    key={match.matchId}
                  >
                    <BracketMatchCard match={match} />
                  </article>
                ))}
              </div>
            ))}
          </div>
        ))}
      </section>
    </div>
  );
}
