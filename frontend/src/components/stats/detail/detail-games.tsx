"use client";

import { ChevronLeft, ChevronRight, Trophy } from "lucide-react";
import Link from "next/link";
import { useRef, useState } from "react";

import { rowNavigation } from "@/components/ui/row-navigation";
import { HeroIcon } from "@/components/analytics/hero-icon";
import { detailGamesErrorMessage } from "@/components/stats/detail/detail-errors";
import { DetailError, DetailSection, EmptyNote, SrOnly } from "@/components/stats/detail/detail-parts";
import { TeamLogo } from "@/components/stats/team-logo";
import { useAnalyticsResource } from "@/hooks/use-analytics-resource";
import { detailGameRow, formatCount, type DetailGameFocus, type DetailGameRow } from "@/lib/public-detail-model";
import {
  DETAIL_GAMES_PAGE_SIZE,
  detailGamesApiPath,
  withDetailPage,
  type DetailGamesFilter,
  type DetailKind,
  type DetailScope,
  type DetailUrlState
} from "@/lib/public-detail-scope";
import { getPublicGamesPage } from "@/lib/public-games-data";
import type { GameRowSide, PublicGamesPage } from "@/lib/public-games-model";
import { classNames } from "@/lib/utils";

const NOT_PARSED_TITLE = "OpenDota has not parsed this game, so its page has the basic scoreboard only.";

const RESULT_TITLES: Record<DetailKind, string> = {
  hero: "The result of the hero's side",
  player: "The result of the player's side",
  team: "The team's result"
};

const DESCRIPTIONS: Record<DetailKind, string> = {
  hero: "Public tournament games with this hero, newest first; the hero is outlined. Dates are UTC and the score is the kill score.",
  player: "The player's public tournament games, newest first; the player's hero is outlined. Dates are UTC and the score is the kill score.",
  team: "The team's public tournament games, newest first. The list also has games with fewer than ten players, which the numbers above leave out. Dates are UTC and the score is the kill score."
};

function focusOf(filter: DetailGamesFilter): DetailGameFocus {
  if ("heroId" in filter) {
    return { heroId: filter.heroId, kind: "hero" };
  }

  return "profileId" in filter ? { kind: "player", profileId: filter.profileId } : { kind: "team", teamId: filter.teamId };
}

function resultText(result: DetailGameRow["result"]) {
  if (!result) return "—";
  return result === "won" ? "Won" : "Lost";
}

function ResultMark({ result }: Readonly<{ result: DetailGameRow["result"] }>) {
  return <span className={classNames("dt-result", result && `is-${result}`)}>{resultText(result)}</span>;
}

/** A side's team (winner marked, linked to its page) over its heroes; the focused hero or player is outlined. */
function SideCell({
  align,
  focus,
  href,
  isFocusSide,
  side
}: Readonly<{ align: "end" | "start"; focus: number[]; href: string | null; isFocusSide: boolean; side: GameRowSide }>) {
  const name = side.name ?? "No team";

  return (
    <div className={classNames("dt-game-side", align === "end" && "is-end", side.isWinner && "is-winner", isFocusSide && "is-focus")}>
      <span className="dt-game-team">
        <span className="dt-game-logo">
          <TeamLogo logoUrl={side.logoUrl} name={side.name} size={18} />
        </span>
        {href ? (
          <Link className="dt-name-link dt-game-team-name" href={href} prefetch={false} title={name}>
            {name}
          </Link>
        ) : (
          <span className="dt-game-team-name" title={name}>
            {name}
          </span>
        )}
        {side.isWinner ? <Trophy aria-label="Winner" className="dt-game-trophy" role="img" size={12} /> : null}
      </span>
      <span className="dt-game-heroes">
        {side.heroes.map((hero, index) => (
          <span
            aria-label={hero.title}
            className={classNames("dt-game-hero", focus.includes(index) && "is-focus")}
            key={hero.key}
            role="img"
            title={hero.title}
          >
            <HeroIcon iconUrl={hero.iconUrl} name={hero.name} size={22} />
          </span>
        ))}
      </span>
    </div>
  );
}

function GameRowView({ row }: Readonly<{ row: DetailGameRow }>) {
  const { base } = row;

  return (
    <tr {...rowNavigation} className="dt-game-row">
      <td className="dt-games-when">
        <span className="dt-game-line">{base.date ?? "—"}</span>
        {base.time ? <span className="dt-game-sub dt-hide-xs">{base.time}</span> : null}
        <span className="dt-game-sub dt-show-xs">
          <ResultMark result={row.result} />
        </span>
      </td>
      <td className="dt-games-result dt-hide-xs">
        <ResultMark result={row.result} />
      </td>
      <td>
        <SideCell
          align="end"
          focus={row.radiantFocus}
          href={row.radiantHref}
          isFocusSide={row.focusSide === "radiant"}
          side={base.radiant}
        />
      </td>
      <td className="dt-games-score">
        <Link aria-label={base.ariaLabel} className="dt-game-link" data-row-link href={base.href} prefetch={false}>
          {base.scoreText}
        </Link>
        {base.parsed ? null : (
          <span className="dt-game-tag" title={NOT_PARSED_TITLE}>
            Not parsed
          </span>
        )}
      </td>
      <td>
        <SideCell
          align="start"
          focus={row.direFocus}
          href={row.direHref}
          isFocusSide={row.focusSide === "dire"}
          side={base.dire}
        />
      </td>
      <td className="dt-games-event dt-hide-lg">
        <span className="dt-game-line" title={base.tournamentTitle ?? undefined}>
          {base.tournamentTitle ?? "—"}
        </span>
        {base.stageText ? (
          <span className="dt-game-sub" title={base.stageText}>
            {base.stageText}
          </span>
        ) : null}
      </td>
      <td className="dt-games-duration ui-num dt-hide-md">{base.duration}</td>
    </tr>
  );
}

function gamesWord(count: number) {
  return `${formatCount(count)} ${count === 1 ? "game" : "games"}`;
}

function useLastPage(data: PublicGamesPage | null, busy: boolean) {
  // While the next page or scope loads, keep the last result visible.
  const [last, setLast] = useState(data);
  if (data && data !== last) setLast(data);
  return data ?? (busy ? last : null);
}

function EmptyGamesPage({ page, onFirst }: Readonly<{ page: PublicGamesPage["page"]; onFirst: () => void }>) {
  if (page.page <= 0 || page.totalElements <= 0) return <EmptyNote>No public games in this scope.</EmptyNote>;
  return (
    <EmptyNote>
      This page is past the end of the list.{" "}
      <button className="ui-button ui-button-quiet ui-button-sm" onClick={onFirst} type="button">
        Go to the first page
      </button>
    </EmptyNote>
  );
}

/**
 * The entity's public games in the page's scope, 25 a page, newest first (`GET /api/public/games` with `heroId`,
 * `profileId` or `teamId`). A row opens the game page; the score is its link for the keyboard, and team names link to
 * their pages. The list never scrolls sideways: the tournament and the duration drop out of a narrow section, and the
 * result moves under the date.
 */
export function DetailGames({
  filter,
  initial,
  kind,
  navigate,
  scope,
  state
}: Readonly<{
  /** `null` when the entity has no id to filter by; the list then says it can't be shown. */
  filter: DetailGamesFilter | null;
  initial: { data: PublicGamesPage; key: string } | null;
  kind: DetailKind;
  navigate: (next: DetailUrlState) => void;
  scope: DetailScope;
  state: DetailUrlState;
}>) {
  const sectionRef = useRef<HTMLElement | null>(null);
  const key = filter ? detailGamesApiPath(filter, scope, state.page) : "";
  const resource = useAnalyticsResource<PublicGamesPage>({
    enabled: filter !== null,
    errorMessage: detailGamesErrorMessage,
    initial,
    key,
    load: (signal) => getPublicGamesPage(key, DETAIL_GAMES_PAGE_SIZE, signal)
  });

  const busy = resource.status === "loading";
  const shown = useLastPage(resource.data, busy);
  const focus = filter ? focusOf(filter) : null;
  // 25 rows at most: cheap enough to build on every render.
  const rows = shown && focus ? shown.items.map((item) => detailGameRow(item, focus, scope)) : [];
  const page = shown?.page ?? null;
  const total = page?.totalElements ?? null;

  function goToPage(next: number) {
    navigate(withDetailPage(state, next));

    const section = sectionRef.current;
    if (section && section.getBoundingClientRect().top < 0) {
      section.scrollIntoView({ block: "start" });
    }
  }

  let body;

  if (!filter) {
    body = <EmptyNote>The games of this {kind} can&apos;t be listed right now.</EmptyNote>;
  } else if (resource.status === "error") {
    body = <DetailError message={resource.error ?? detailGamesErrorMessage(null)} onRetry={resource.reload} />;
  } else if (!shown || !page) {
    body = (
      <output aria-busy="true" aria-label="Loading games">
        <span aria-hidden="true" className="ui-bone dt-bone-games" />
      </output>
    );
  } else if (rows.length === 0) {
    body = <EmptyGamesPage page={page} onFirst={() => goToPage(0)} />;
  } else {
    const first = page.page * page.size + 1;
    const lastShown = page.page * page.size + rows.length;

    body = (
      <>
        <div className={classNames("dt-table-wrap", busy && "is-busy")}>
          <table className="ui-table dt-table dt-games-table">
            <caption className="dt-sr-only">Games, newest first</caption>
            <thead>
              <tr>
                <th className="dt-games-when" scope="col">
                  Date (UTC)
                </th>
                <th className="dt-games-result dt-hide-xs" scope="col" title={RESULT_TITLES[kind]}>
                  Result
                </th>
                <th className="dt-games-radiant" scope="col">
                  Radiant
                </th>
                <th className="dt-games-score" scope="col" title="Kill score, Radiant : Dire">
                  Score
                </th>
                <th className="dt-games-dire" scope="col">
                  Dire
                </th>
                <th className="dt-games-event dt-hide-lg" scope="col">
                  Tournament
                </th>
                <th className="dt-games-duration ui-num dt-hide-md" scope="col">
                  Duration
                </th>
              </tr>
            </thead>
            <tbody>
              {rows.map((row) => (
                <GameRowView key={row.base.key} row={row} />
              ))}
            </tbody>
          </table>
        </div>
        <nav aria-label="Pages of games" className="dt-pager">
          <span className="ui-muted">
            {formatCount(first)}–{formatCount(lastShown)} of {gamesWord(page.totalElements)}
            {page.totalPages > 1 ? ` · page ${page.page + 1} of ${page.totalPages}` : null}
            {busy && <SrOnly> · Loading</SrOnly>}
          </span>
          {page.totalPages > 1 && (
            <div className="dt-pager-controls">
              <button
                className="ui-button ui-button-ghost ui-button-sm"
                disabled={!page.hasPrevious || busy}
                onClick={() => goToPage(page.page - 1)}
                type="button"
              >
                <ChevronLeft aria-hidden="true" size={14} />
                Previous
              </button>
              <button
                className="ui-button ui-button-ghost ui-button-sm"
                disabled={!page.hasNext || busy}
                onClick={() => goToPage(page.page + 1)}
                type="button"
              >
                Next
                <ChevronRight aria-hidden="true" size={14} />
              </button>
            </div>
          )}
        </nav>
      </>
    );
  }

  return (
    <DetailSection
      busy={busy}
      count={total === null ? null : gamesWord(total)}
      description={DESCRIPTIONS[kind]}
      id="games"
      sectionRef={sectionRef}
      title="Games"
    >
      {body}
    </DetailSection>
  );
}
