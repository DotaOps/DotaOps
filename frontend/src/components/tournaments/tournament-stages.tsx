"use client";

import { useSearchParams } from "next/navigation";
import { useEffect, useMemo, useState } from "react";

import { rowNavigation } from "@/components/ui/row-navigation";
import { BracketMatchCard, BracketView, GroupPlaces, StandingsView } from "@/components/tournaments/tournament-views";
import { getPublicTournamentBracket, type BracketMatch, type TournamentBracket } from "@/lib/tournament-bracket-data";
import type { GroupStanding, PublicTournamentGroup } from "@/lib/tournament-group-data";
import {
  bracketParts,
  defaultStage,
  groupsInFormat,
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
  refreshKey,
  stages,
  standings,
  teamSlugs,
  tournamentId
}: Readonly<{
  /** The playoffs bracket the page loaded; `null` when it has none or it couldn't be loaded. */
  bracket: TournamentBracket | null;
  /** Changes when the page refreshes, so an open stage loads again. */
  refreshKey: number;
  stages: TournamentStage[];
  standings: GroupStanding[];
  teamSlugs?: ReadonlyMap<string, string | null>;
  tournamentId: string;
}>) {
  const chosen = useSearchParams().get("stage");
  function setChosen(name: string) {
    const url = new URL(window.location.href);
    url.searchParams.set("stage", name);
    url.searchParams.set("view", "bracket");
    window.history.replaceState(null, "", url);
  }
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
              onClick={() => setChosen(stage.name)}
              type="button"
            >
              {stageLabel(stage.name)}
            </button>
          ))}
        </fieldset>
      ) : null}
      <StageContent stage={active} stageBracket={stageBracket} standings={standings} teamSlugs={teamSlugs} />
    </div>
  );
}

function StageContent({
  stage,
  stageBracket,
  standings,
  teamSlugs
}: Readonly<{
  stage: TournamentStage;
  stageBracket: StageBracket;
  standings: GroupStanding[];
  teamSlugs?: ReadonlyMap<string, string | null>;
}>) {
  const roundRobin = groupsInFormat(stage, "round_robin");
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

  return (
    <div className="ui-stack">
      {roundRobin.length > 0 ? <StandingsView groups={roundRobin} standings={standings} teamSlugs={teamSlugs} /> : null}
      {groupsInFormat(stage, "gsl").length > 0 ? (
        <div className="td-stage-groups">
          {groupsInFormat(stage, "gsl").map((group) => (
            <GslGroup group={group} key={group.groupId} matches={matches} />
          ))}
        </div>
      ) : null}
      {groupsInFormat(stage, "swiss").map((group) => (
        <section aria-label={group.groupName} className="ui-stack" key={group.groupId}>
          <SwissView label={`${group.groupName} rounds`} matches={matches.filter((match) => sameId(match.groupId, group.groupId))} />
          <StandingsView groups={[group]} standings={standings} teamSlugs={teamSlugs} />
        </section>
      ))}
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
