"use client";

import { Trophy } from "lucide-react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useMemo } from "react";
import type { MouseEvent } from "react";

import { HeroIcon } from "@/components/analytics/hero-icon";
import {
  StatsPager,
  statsPlural,
  useStatsScrollArea,
  type StatsTableControls
} from "@/components/stats/stats-table";
import { TeamLogo } from "@/components/stats/team-logo";
import { EmptyState } from "@/components/ui/ui";
import { publicGameRow, type GameRow, type GameRowSide } from "@/lib/public-games-model";
import type { StatsGamesResult } from "@/lib/public-stats-data";
import type { StatsDetailScope } from "@/lib/public-stats-paths";
import { classNames } from "@/lib/utils";

const NOT_PARSED_TITLE = "OpenDota has not parsed this game, so its page has the basic scoreboard only.";

/**
 * A side's team (winner marked) over its five heroes; the hero's title names the player. The team name links to the
 * team page; the row's click handler leaves links alone.
 */
function SideCell({ align, side }: Readonly<{ align: "end" | "start"; side: GameRowSide }>) {
  const teamTitle = side.name ? (side.tag && side.tag !== side.name ? `${side.name} (${side.tag})` : side.name) : "No team";

  return (
    <div className={classNames("st-game-side", align === "end" && "is-end", side.isWinner && "is-winner")}>
      <span className="st-game-team" title={side.isWinner ? `${teamTitle}: won` : teamTitle}>
        <span className="st-game-logo">
          <TeamLogo logoUrl={side.logoUrl} name={side.name} size={20} />
        </span>
        {side.href ? (
          <Link className="st-name-text st-game-team-link" href={side.href} prefetch={false}>
            {side.name ?? "No team"}
          </Link>
        ) : (
          <span className="st-name-text">{side.name ?? "No team"}</span>
        )}
        {side.isWinner ? <Trophy aria-label="Winner" className="st-game-trophy" role="img" size={12} /> : null}
      </span>
      <span className="st-game-heroes">
        {side.heroes.map((hero) => (
          <span aria-label={hero.title} className="st-game-hero" key={hero.key} role="img" title={hero.title}>
            <HeroIcon iconUrl={hero.iconUrl} name={hero.name} size={24} />
          </span>
        ))}
      </span>
    </div>
  );
}

function GameTableRow({ onOpen, row }: Readonly<{ onOpen: (event: MouseEvent<HTMLTableRowElement>, href: string) => void; row: GameRow }>) {
  return (
    <tr className="st-game-row" onClick={(event) => onOpen(event, row.href)}>
      <td className="st-games-when">
        <span className="st-game-line">{row.date ?? "—"}</span>
        {row.time ? <span className="st-game-sub">{row.time}</span> : null}
      </td>
      <td className="st-hide-sm">
        <span className="st-game-line" title={row.tournamentTitle ?? undefined}>
          {row.tournamentTitle ?? "—"}
        </span>
        {row.stageText ? (
          <span className="st-game-sub" title={row.stageText}>
            {row.stageText}
          </span>
        ) : null}
      </td>
      <td>
        <SideCell align="end" side={row.radiant} />
      </td>
      <td className="st-games-score">
        <Link aria-label={row.ariaLabel} className="st-game-link" href={row.href} prefetch={false}>
          {row.scoreText}
        </Link>
        {row.parsed ? null : (
          <span className="st-game-tag" title={NOT_PARSED_TITLE}>
            Not parsed
          </span>
        )}
      </td>
      <td>
        <SideCell align="start" side={row.dire} />
      </td>
      <td className="ui-num st-hide-md">{row.duration}</td>
      <td className="st-hide-md">
        <span className="st-game-line">{row.patch}</span>
      </td>
    </tr>
  );
}

/**
 * The Matches tab of /stats: public games, newest first, a page at a time. A row opens the game page; the score is its
 * link for the keyboard. The team names link to the team pages with `linkScope`, the list's tournament, patch and time
 * range (none when it is left out). The table never scrolls sideways: duration and patch drop out of a narrow results
 * area, then the tournament, and the hero icons shrink.
 */
export function GamesResults({
  controls,
  linkScope = null,
  result
}: Readonly<{ controls: StatsTableControls; linkScope?: StatsDetailScope | null; result: StatsGamesResult }>) {
  const router = useRouter();
  const { items, page } = result;
  const rows = useMemo(() => items.map((item) => publicGameRow(item, linkScope)), [items, linkScope]);
  const pastTheEnd = rows.length === 0 && page.totalElements > 0 && page.page > 0;
  const scrollRef = useStatsScrollArea(`${page.page}|${page.size}|${rows[0]?.key ?? ""}`, rows.length > 0);

  // The whole row opens the game; links, a text selection and modifier clicks keep their usual meaning.
  function openRow(event: MouseEvent<HTMLTableRowElement>, href: string) {
    if (event.defaultPrevented || event.button !== 0) {
      return;
    }

    if (event.target instanceof Element && event.target.closest("a, button")) {
      return;
    }

    if (window.getSelection()?.toString()) {
      return;
    }

    if (event.metaKey || event.ctrlKey || event.shiftKey) {
      window.open(href, "_blank", "noopener");
      return;
    }

    router.push(href);
  }

  return (
    <section aria-busy={controls.busy} aria-label="Games" className="st-results">
      <div className="st-summary">
        <div className="st-summary-text">
          <strong>
            {statsPlural(page.totalElements, "matches")}
            {controls.busy ? <span className="ui-muted st-loading-note"> · Loading…</span> : null}
          </strong>
          <span className="ui-muted">
            Public tournament games, newest first. Dates are UTC and the score is the kill score. Point at a hero to see
            its player; click a game to open it.
          </span>
        </div>
      </div>

      {rows.length === 0 ? (
        pastTheEnd ? (
          <EmptyState
            action={
              <button className="ui-button ui-button-ghost ui-button-sm" onClick={controls.onFirstPage} type="button">
                Go to the first page
              </button>
            }
            detail={`The list has ${statsPlural(page.totalElements, "matches")}; this page is past its end.`}
            title="Nothing on this page."
          />
        ) : (
          <EmptyState
            action={
              controls.hasFilters ? (
                <button className="ui-button ui-button-ghost ui-button-sm" onClick={controls.onReset} type="button">
                  Reset filters
                </button>
              ) : undefined
            }
            detail="No public tournament games match these filters. Try another tournament, team, hero, patch or date range."
            title="No games to show."
          />
        )
      ) : (
        <>
          <div className={classNames("ui-table-wrap st-table-wrap", controls.busy && "is-busy")} ref={scrollRef}>
            <table className="ui-table st-table st-games-table">
              <thead>
                <tr>
                  <th className="st-games-when" scope="col">
                    Date (UTC)
                  </th>
                  <th className="st-games-event st-hide-sm" scope="col">
                    Tournament
                  </th>
                  <th className="st-games-radiant" scope="col">
                    Radiant
                  </th>
                  <th className="st-games-score" scope="col" title="Kill score, Radiant : Dire">
                    Score
                  </th>
                  <th className="st-games-dire" scope="col">
                    Dire
                  </th>
                  <th className="st-games-duration ui-num st-hide-md" scope="col">
                    Duration
                  </th>
                  <th className="st-games-patch st-hide-md" scope="col">
                    Patch
                  </th>
                </tr>
              </thead>
              <tbody>
                {rows.map((row) => (
                  <GameTableRow key={row.key} onOpen={openRow} row={row} />
                ))}
              </tbody>
            </table>
          </div>
          <StatsPager controls={controls} page={page} rowsShown={rows.length} tab="matches" />
        </>
      )}
    </section>
  );
}
