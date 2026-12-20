"use client";

import { useMemo, useState } from "react";
import type { TournamentMatch } from "@/lib/tournament-match-data";

function poolKey(match: TournamentMatch) {
  return match.groupId ?? match.stageName ?? "Playoffs";
}

/** Keep organizer and spectator searches on the same groups and round numbers. */
export function useMatchFilters(matches: TournamentMatch[] | null, onReset?: () => void) {
  const [selectedPool, setSelectedPool] = useState("");
  const [selectedRound, setSelectedRound] = useState("");
  const [search, setSearch] = useState("");
  const [limit, setLimit] = useState(40);

  function resetList() {
    onReset?.();
    setLimit(40);
  }

  const pools = useMemo(() => {
    const names = new Map<string, string>();
    for (const match of matches ?? []) {
      const bracketName = match.bracketPosition ? match.stageName : null;
      const name = match.groupId
        ? match.groupName ?? bracketName ?? match.roundName?.replace(/ · Round \d+$/, "") ?? "Group stage"
        : match.stageName ?? "Playoffs";
      names.set(poolKey(match), name);
    }
    return names;
  }, [matches]);
  const pool = pools.has(selectedPool) ? selectedPool : "";
  const inPool = useMemo(() => (matches ?? []).filter((match) => !pool || poolKey(match) === pool), [matches, pool]);
  const rounds = [...new Set(inPool.map((match) => match.roundNumber))].sort((a, b) => a - b);
  const round = rounds.includes(Number(selectedRound)) ? selectedRound : "";
  const filtered = useMemo(() => {
    const query = search.trim().toLowerCase();
    return inPool.filter((match) =>
      (!round || String(match.roundNumber) === round) &&
      (!query || [match.teamA.name, match.teamB.name].some((name) => name.toLowerCase().includes(query)))
    );
  }, [inPool, round, search]);

  const controls = (
    <div className="ui-row td-schedule-tools">
      <input
        aria-label="Search by team"
        className="ui-input"
        type="search"
        placeholder="Search by team"
        value={search}
        onChange={(event) => { setSearch(event.target.value); resetList(); }}
      />
      {pools.size > 1 ? (
        <select aria-label="Group or stage" className="ui-input" value={pool}
          onChange={(event) => { setSelectedPool(event.target.value); setSelectedRound(""); resetList(); }}>
          <option value="">All groups & stages</option>
          {[...pools].sort((a, b) => a[1].localeCompare(b[1])).map(([key, name]) =>
            <option key={key} value={key}>{name}</option>)}
        </select>
      ) : null}
      <select className="ui-input" aria-label="Round" value={round}
        onChange={(event) => { setSelectedRound(event.target.value); resetList(); }}>
        <option value="">All rounds</option>
        {rounds.map((number) => <option key={number} value={number}>Round {number}</option>)}
      </select>
      {pool || round || search ? (
        <button className="ui-button ui-button-quiet ui-button-sm" type="button"
          onClick={() => { setSelectedRound(""); setSelectedPool(""); setSearch(""); resetList(); }}>Clear filters</button>
      ) : null}
    </div>
  );

  function more(count: number) {
    return count > limit ? (
      <button type="button" className="ui-button ui-button-ghost ui-button-sm" onClick={() => setLimit(limit + 40)}>
        Show more · {count - limit} remaining
      </button>
    ) : null;
  }

  return { controls, filtered, limit, more };
}
