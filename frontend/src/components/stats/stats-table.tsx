"use client";

import { ArrowDown, ArrowUp, ArrowUpDown, ChevronLeft, ChevronRight, Copy, Download } from "lucide-react";
import Link from "next/link";
import { useEffect, useMemo, useRef, useState } from "react";
import type { PointerEvent as ReactPointerEvent, ReactNode } from "react";

import { HeroIcon } from "@/components/analytics/hero-icon";
import { TeamLogo } from "@/components/stats/team-logo";
import { StatsValueChart, statsValueSpread } from "@/components/stats/stats-value-chart";
import { TipBubble } from "@/components/ui/tooltip-layer";
import { EmptyState } from "@/components/ui/ui";
import { glossaryTip } from "@/lib/stat-glossary";
import type { StatsPageInfo, StatsScope, StatsTableResult } from "@/lib/public-stats-data";
import type { StatsDetailScope } from "@/lib/public-stats-paths";
import {
  DRAFT_RATE_KEYS,
  HERO_STATS_COLUMNS,
  PLAYER_STATS_COLUMNS,
  SMALL_SAMPLE_GAMES,
  STATS_VIEWS,
  TEAM_STATS_COLUMNS,
  cellValue,
  formatStatsValue,
  heroRowHref,
  isSmallSample,
  playerRowHrefs,
  statsColorScale,
  statsCsvFileName,
  statsDelimited,
  statsTint,
  statsViewColumns,
  statsViewOf,
  teamRowHref,
  type StatsColumn
} from "@/lib/public-stats-table";
import {
  statsPageSizes,
  type StatsSortDirection,
  type StatsTab,
  type StatsTableTab
} from "@/lib/public-stats-url-state";
import { classNames } from "@/lib/utils";

const NOUNS: Record<StatsTab, { one: string; many: string }> = {
  heroes: { many: "heroes", one: "hero" },
  matches: { many: "games", one: "game" },
  players: { many: "players", one: "player" },
  teams: { many: "teams", one: "team" }
};

interface TableControls {
  busy: boolean;
  direction: StatsSortDirection;
  hasFilters: boolean;
  /** The position filter is set (heroes: bans and their rates are then empty). */
  hasPosition: boolean;
  onFirstPage: () => void;
  onPage: (page: number) => void;
  onPageSize: (size: number) => void;
  onReset: () => void;
  onSort: (sortKey: string) => void;
  onView: (view: string) => void;
  sort: string;
  /** The column view of the URL. */
  view: string;
}

type ShownColumn<Row> = { column: StatsColumn<Row>; hide?: "md" | "sm" };

/** The class that drops a column from a narrow table (stats.css, container queries on `.st-results`). */
function hideClass(hide: "md" | "sm" | undefined) {
  return hide ? `st-hide-${hide}` : undefined;
}

export function statsPlural(count: number, tab: StatsTab) {
  return `${count.toLocaleString("en-US")} ${count === 1 ? NOUNS[tab].one : NOUNS[tab].many}`;
}

function gamesText(count: number | null) {
  if (count === null) {
    return "— games";
  }

  return `${count.toLocaleString("en-US")} ${count === 1 ? "game" : "games"}`;
}

function scopeNote(tab: StatsTableTab, scope: StatsScope, hasPosition: boolean) {
  switch (tab) {
    case "heroes":
      return hasPosition
        ? "Bans, ban rate and contest rate are empty with a position filter: a ban has no position."
        : `Pick rate is out of all ${gamesText(scope.games)} in scope; ban and contest rates are out of the ${gamesText(scope.gamesWithDraft)} with a draft.`;
    case "players":
      return "Only players with a linked profile are listed. The team is the one the player played the most games for.";
    case "teams":
      return "Only complete games (all ten players imported) count. K, D, A, GPM, XPM, LH and DN are team totals per game.";
  }
}

function SortIcon({ active, direction }: Readonly<{ active: boolean; direction: StatsSortDirection }>) {
  if (!active) {
    return <ArrowUpDown aria-hidden="true" className="st-sort-idle" size={12} />;
  }

  return direction === "asc" ? <ArrowUp aria-hidden="true" size={12} /> : <ArrowDown aria-hidden="true" size={12} />;
}

/** The header's tooltip text: the column's own description, else the glossary's, with the games it is out of. */
function headerTip<Row>(column: StatsColumn<Row>, scope: StatsScope) {
  const explained =
    column.description ?? glossaryTip(column.title)?.text ?? glossaryTip(column.label)?.text ?? undefined;

  if (DRAFT_RATE_KEYS.has(column.key) && scope.gamesWithDraft !== null) {
    return `${explained ?? ""} Out of ${gamesText(scope.gamesWithDraft)} with a draft.`.trim();
  }

  if (column.key === "pickRate" && scope.games !== null) {
    return `${explained ?? ""} Out of ${gamesText(scope.games)} in scope.`.trim();
  }

  return explained;
}

type CellHover = { anchor: DOMRect; key: string; row: number };

/** The hovered number cell of the table, for its value chart; cleared on leave and scroll. */
function useCellHover() {
  const [hover, setHover] = useState<CellHover | null>(null);
  const timer = useRef<number | null>(null);

  useEffect(() => {
    if (!hover) {
      return;
    }

    const clear = () => setHover(null);
    window.addEventListener("scroll", clear, true);
    return () => window.removeEventListener("scroll", clear, true);
  }, [hover]);

  useEffect(() => () => {
    if (timer.current !== null) {
      window.clearTimeout(timer.current);
    }
  }, []);

  function onOver(event: ReactPointerEvent<HTMLElement>) {
    const cell = event.target instanceof Element ? event.target.closest<HTMLElement>("td[data-col]") : null;

    if (timer.current !== null) {
      window.clearTimeout(timer.current);
      timer.current = null;
    }

    if (!cell) {
      setHover(null);
      return;
    }

    const key = cell.dataset.col ?? "";
    const row = Number(cell.dataset.row);

    if (hover && hover.key === key && hover.row === row) {
      return;
    }

    setHover(null);
    timer.current = window.setTimeout(() => setHover({ anchor: cell.getBoundingClientRect(), key, row }), 150);
  }

  function onLeave() {
    if (timer.current !== null) {
      window.clearTimeout(timer.current);
      timer.current = null;
    }
    setHover(null);
  }

  return { hover, onLeave, onOver };
}

/** A name with its icon; with `href`, both are one link to the hero, player or team page. */
function NameCell({ children, href, icon }: Readonly<{ children: ReactNode; href?: string | null; icon?: ReactNode }>) {
  const content = (
    <>
      {icon}
      <span className="st-name-text">{children}</span>
    </>
  );

  return href ? (
    <Link className="st-name st-name-link" href={href} prefetch={false}>
      {content}
    </Link>
  ) : (
    <span className="st-name">{content}</span>
  );
}

/**
 * One page of rows with sortable headers, value colors and dimmed small samples. Shows only the columns of the active
 * view; the colors are computed over every column, so they do not change with the view.
 */
function StatsGrid<Row extends { games: number | null }>({
  allColumns,
  columns,
  controls,
  identityCell,
  rankOffset,
  rowKey,
  rows,
  scope
}: Readonly<{
  allColumns: readonly StatsColumn<Row>[];
  columns: readonly ShownColumn<Row>[];
  controls: TableControls;
  /** Custom content of the name-like columns; `undefined` falls back to the formatted value. */
  identityCell: (row: Row, column: StatsColumn<Row>) => ReactNode | undefined;
  rankOffset: number;
  rowKey: (row: Row, index: number) => string;
  rows: readonly Row[];
  scope: StatsScope;
}>) {
  const shades = useMemo(() => statsColorScale(rows, allColumns), [rows, allColumns]);
  const { hover, onLeave, onOver } = useCellHover();
  const hoverColumn = hover ? columns.find((entry) => entry.column.key === hover.key)?.column : undefined;
  const hoverValue = hover && hoverColumn ? cellValue(rows[hover.row], hoverColumn) : null;
  const spread =
    hoverColumn && typeof hoverValue === "number"
      ? statsValueSpread(
          rows.map((row) => cellValue(row, hoverColumn)).filter((value): value is number => typeof value === "number"),
          hoverValue,
          hoverColumn.better
        )
      : null;

  return (
    <table className="ui-table st-table">
      <thead>
        <tr>
          <th aria-label="Rank" className="st-rank ui-num" data-tip-title="Rank" scope="col">
            #
          </th>
          {columns.map(({ column, hide }, index) => {
            const active = controls.sort === column.key;
            const numeric = column.kind !== "text";

            return (
              <th
                aria-sort={active ? (controls.direction === "asc" ? "ascending" : "descending") : undefined}
                className={classNames(numeric && "ui-num", index === 0 && "st-identity", hideClass(hide))}
                key={column.key}
                data-tip={headerTip(column, scope)}
                data-tip-title={column.title}
                scope="col"
              >
                {column.sortable ? (
                  <button
                    className={classNames("st-sort", active && "is-active")}
                    onClick={() => controls.onSort(column.key)}
                    type="button"
                  >
                    {column.label}
                    <SortIcon active={active} direction={controls.direction} />
                  </button>
                ) : (
                  column.label
                )}
              </th>
            );
          })}
        </tr>
      </thead>
      <tbody data-tip-owner="" onPointerLeave={onLeave} onPointerOver={onOver}>
        {rows.map((row, rowIndex) => {
          const small = isSmallSample(row.games);

          return (
            <tr className={classNames(small && "is-small-sample")} key={rowKey(row, rowIndex)}>
              <td className="st-rank ui-num">{rankOffset + rowIndex + 1}</td>
              {columns.map(({ column, hide }, index) => {
                const custom = identityCell(row, column);
                const charted = column.kind !== "text" && column.kind !== "position";
                const tint = statsTint(shades[rowIndex]?.[column.key] ?? null);

                return (
                  <td
                    className={classNames(
                      column.kind !== "text" && "ui-num",
                      index === 0 && "st-identity",
                      hideClass(hide)
                    )}
                    data-col={charted ? column.key : undefined}
                    data-row={charted ? rowIndex : undefined}
                    key={column.key}
                    style={tint ? { backgroundColor: tint } : undefined}
                  >
                    {custom === undefined ? formatStatsValue(cellValue(row, column), column.kind) : custom}
                  </td>
                );
              })}
            </tr>
          );
        })}
      </tbody>
      {hover && hoverColumn && spread ? (
        <TipBubble anchor={hover.anchor}>
          <StatsValueChart kind={hoverColumn.kind} spread={spread} title={hoverColumn.title} />
        </TipBubble>
      ) : null}
    </table>
  );
}

/** Copy (TSV) and CSV download of the loaded rows, with a short spoken confirmation. */
function ExportActions<Row>({
  columns,
  rows,
  tab
}: Readonly<{ columns: readonly StatsColumn<Row>[]; rows: readonly Row[]; tab: StatsTableTab }>) {
  const [notice, setNotice] = useState<string | null>(null);

  useEffect(() => {
    if (!notice) {
      return;
    }

    const timer = window.setTimeout(() => setNotice(null), 4000);
    return () => window.clearTimeout(timer);
  }, [notice]);

  const rowsLabel = `${rows.length.toLocaleString("en-US")} ${rows.length === 1 ? "row" : "rows"}`;

  function copy() {
    const text = statsDelimited(rows, columns, "tsv");

    if (!navigator.clipboard?.writeText) {
      setNotice("Copying isn't available in this browser. Use Export CSV instead.");
      return;
    }

    navigator.clipboard.writeText(text).then(
      () => setNotice(`Copied ${rowsLabel} with headers.`),
      () => setNotice("Copying didn't work. Use Export CSV instead.")
    );
  }

  function download() {
    // The byte order mark makes spreadsheet apps read the names as UTF-8.
    const blob = new Blob([`﻿${statsDelimited(rows, columns, "csv")}`], { type: "text/csv;charset=utf-8" });
    const url = URL.createObjectURL(blob);
    const link = document.createElement("a");

    link.href = url;
    link.download = statsCsvFileName(tab, new Date());
    document.body.appendChild(link);
    link.click();
    link.remove();
    window.setTimeout(() => URL.revokeObjectURL(url), 1000);
    setNotice(`Exported ${rowsLabel}.`);
  }

  return (
    <div className="st-actions">
      <span aria-live="polite" className="ui-muted st-notice" role="status">
        {notice}
      </span>
      <button className="ui-button ui-button-ghost ui-button-sm" disabled={rows.length === 0} onClick={copy} title="Copy the rows on this page as tab-separated text" type="button">
        <Copy aria-hidden="true" size={14} />
        Copy
      </button>
      <button className="ui-button ui-button-ghost ui-button-sm" disabled={rows.length === 0} onClick={download} title="Download the rows on this page as a CSV file" type="button">
        <Download aria-hidden="true" size={14} />
        Export CSV
      </button>
    </div>
  );
}

/**
 * The column views of the tab. When the sorted column is not on screen (another view, or dropped from a narrow
 * table), a note names it, so the order of the rows stays explained.
 */
function ViewBar<Row>({
  columns,
  controls,
  shown,
  tab
}: Readonly<{
  columns: readonly StatsColumn<Row>[];
  controls: TableControls;
  shown: readonly ShownColumn<Row>[];
  tab: StatsTableTab;
}>) {
  const views = STATS_VIEWS[tab];
  const active = statsViewOf(tab, controls.view);
  const sorted = columns.find((column) => column.key === controls.sort);
  const sortedEntry = shown.find((entry) => entry.column.key === controls.sort);
  const noteClass = !sortedEntry ? "" : sortedEntry.hide ? `st-show-${sortedEntry.hide}` : null;

  return (
    <div className="st-viewbar">
      <div aria-label="Columns" className="ui-segmented st-views" role="group">
        {views.map((view) => (
          <button
            aria-pressed={view.id === active.id}
            className={classNames("ui-segment", view.id === active.id && "is-active")}
            key={view.id}
            onClick={() => {
              if (view.id !== active.id) {
                controls.onView(view.id);
              }
            }}
            type="button"
          >
            {view.label}
          </button>
        ))}
      </div>
      {sorted && noteClass !== null ? (
        <span className={classNames("ui-muted st-sort-note", noteClass)}>
          Sorted by {sorted.title} ({controls.direction === "asc" ? "lowest" : "highest"} first)
        </span>
      ) : null}
    </div>
  );
}

/** Rows shown, page size and previous/next; the sizes offered depend on the tab (games are taller rows). */
export function StatsPager({
  controls,
  page,
  rowsShown,
  tab
}: Readonly<{
  controls: Pick<TableControls, "busy" | "onPage" | "onPageSize">;
  page: StatsPageInfo;
  rowsShown: number;
  tab: StatsTab;
}>) {
  const first = page.page * page.size + 1;
  const last = page.page * page.size + rowsShown;
  const offered = statsPageSizes(tab);
  const sizes = offered.includes(page.size) ? offered : [...offered, page.size].sort((a, b) => a - b);

  return (
    <nav aria-label={`Pages of ${NOUNS[tab].many}`} className="st-pager">
      <span className="ui-muted">
        {rowsShown > 0
          ? `${first.toLocaleString("en-US")}–${last.toLocaleString("en-US")} of ${statsPlural(page.totalElements, tab)}`
          : statsPlural(page.totalElements, tab)}
        {page.totalPages > 1 ? ` · page ${page.page + 1} of ${page.totalPages}` : null}
      </span>
      <div className="st-pager-controls">
        <label className="st-page-size">
          <span className="ui-label">Rows per page</span>
          <select
            className="ui-input"
            onChange={(event) => controls.onPageSize(Number(event.target.value))}
            value={page.size}
          >
            {sizes.map((size) => (
              <option key={size} value={size}>
                {size}
              </option>
            ))}
          </select>
        </label>
        <button
          className="ui-button ui-button-ghost ui-button-sm"
          disabled={!page.hasPrevious || controls.busy}
          onClick={() => controls.onPage(page.page - 1)}
          type="button"
        >
          <ChevronLeft aria-hidden="true" size={14} />
          Previous
        </button>
        <button
          className="ui-button ui-button-ghost ui-button-sm"
          disabled={!page.hasNext || controls.busy}
          onClick={() => controls.onPage(page.page + 1)}
          type="button"
        >
          Next
          <ChevronRight aria-hidden="true" size={14} />
        </button>
      </div>
    </nav>
  );
}

/**
 * The scroll area of a results table: a new page, sort or filter starts at the top, and the scrollbar's track starts
 * below the sticky header (stats.css), whose height changes when labels wrap.
 */
export function useStatsScrollArea(resetKey: string, hasRows: boolean) {
  const scrollRef = useRef<HTMLDivElement | null>(null);

  useEffect(() => {
    scrollRef.current?.scrollTo({ top: 0 });
  }, [resetKey]);

  useEffect(() => {
    const wrap = scrollRef.current;
    const head = wrap?.querySelector("thead");

    if (!wrap || !head || typeof ResizeObserver === "undefined") {
      return;
    }

    const observer = new ResizeObserver(() => {
      wrap.style.setProperty("--st-head-height", `${Math.ceil(head.getBoundingClientRect().height)}px`);
    });
    observer.observe(head);
    return () => observer.disconnect();
  }, [hasRows]);

  return scrollRef;
}

function TableSection<Row extends { games: number | null }>({
  columns,
  controls,
  identityCell,
  result,
  rowKey,
  rows,
  tab
}: Readonly<{
  columns: readonly StatsColumn<Row>[];
  controls: TableControls;
  identityCell: (row: Row, column: StatsColumn<Row>) => ReactNode | undefined;
  result: StatsTableResult;
  rowKey: (row: Row, index: number) => string;
  rows: readonly Row[];
  tab: StatsTableTab;
}>) {
  const { page, scope } = result;
  const shown = useMemo(() => statsViewColumns(columns, statsViewOf(tab, controls.view)), [columns, tab, controls.view]);
  const pastTheEnd = rows.length === 0 && page.totalElements > 0 && page.page > 0;
  // A new page or sort starts at the top of the table.
  const scrollRef = useStatsScrollArea(`${page.page}|${result.sort}|${result.direction}`, rows.length > 0);

  return (
    <section aria-busy={controls.busy} className="st-results" aria-label={`${NOUNS[tab].one} stats`}>
      <div className="st-summary">
        <div className="st-summary-text">
          <strong>
            {gamesText(scope.games)} in scope
            {tab === "heroes" ? ` · ${gamesText(scope.gamesWithDraft)} with a draft` : null}
            {controls.busy ? <span className="ui-muted st-loading-note"> · Loading…</span> : null}
          </strong>
          <span className="ui-muted">{scopeNote(tab, scope, controls.hasPosition && tab === "heroes")}</span>
          <span className="ui-muted">
            Colors compare the rows on this page: green is better, red is worse, and fewer deaths and losses are better.
            Rows under {SMALL_SAMPLE_GAMES} games are dimmed and not colored.
          </span>
        </div>
        <ExportActions columns={columns} rows={rows} tab={tab} />
      </div>

      {rows.length === 0 ? (
        pastTheEnd ? (
          <EmptyState
            action={
              <button className="ui-button ui-button-ghost ui-button-sm" onClick={controls.onFirstPage} type="button">
                Go to the first page
              </button>
            }
            detail={`The table has ${statsPlural(page.totalElements, tab)}; this page is past its end.`}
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
            detail={
              scope.games === 0
                ? "No public tournament games match these filters. Try another tournament, patch or date range."
                : "No rows match these filters. Try a shorter search or a lower minimum of games."
            }
            title={`No ${NOUNS[tab].many} to show.`}
          />
        )
      ) : (
        <>
          <ViewBar columns={columns} controls={controls} shown={shown} tab={tab} />
          <div className={classNames("ui-table-wrap st-table-wrap", controls.busy && "is-busy")} ref={scrollRef}>
            <StatsGrid
              allColumns={columns}
              columns={shown}
              controls={controls}
              identityCell={identityCell}
              rankOffset={page.page * page.size}
              rowKey={rowKey}
              rows={rows}
              scope={scope}
            />
          </div>
          <StatsPager controls={controls} page={page} rowsShown={rows.length} tab={tab} />
        </>
      )}
    </section>
  );
}

/**
 * The loaded table of the active tab: the columns and name cells differ per tab. Hero, player and team names link to
 * their pages with `linkScope`, the table's tournament, patch and time range.
 */
export function StatsResults({
  controls,
  linkScope,
  result
}: Readonly<{ controls: TableControls; linkScope: StatsDetailScope; result: StatsTableResult }>) {
  switch (result.tab) {
    case "heroes":
      return (
        <TableSection
          columns={HERO_STATS_COLUMNS}
          controls={controls}
          identityCell={(row, column) =>
            column.key === "name" ? (
              <NameCell
                href={heroRowHref(row, linkScope)}
                icon={<HeroIcon iconUrl={row.iconUrl} name={row.name} size={24} />}
              >
                {row.name ?? "Unknown hero"}
              </NameCell>
            ) : undefined
          }
          result={result}
          rowKey={(row, index) => row.heroId ?? `hero-${row.dotaHeroId ?? index}`}
          rows={result.items}
          tab="heroes"
        />
      );
    case "players":
      return (
        <TableSection
          columns={PLAYER_STATS_COLUMNS}
          controls={controls}
          identityCell={(row, column) => {
            if (column.key === "name") {
              return <NameCell href={playerRowHrefs(row, linkScope).player}>{row.name ?? "Unknown player"}</NameCell>;
            }

            if (column.key === "teamName" && row.teamName) {
              return (
                <NameCell
                  href={playerRowHrefs(row, linkScope).team}
                  icon={<TeamLogo logoUrl={row.teamLogoUrl} name={row.teamName} size={20} />}
                >
                  {row.teamName}
                </NameCell>
              );
            }

            return undefined;
          }}
          result={result}
          rowKey={(row, index) => row.profileId ?? `player-${index}`}
          rows={result.items}
          tab="players"
        />
      );
    case "teams":
      return (
        <TableSection
          columns={TEAM_STATS_COLUMNS}
          controls={controls}
          identityCell={(row, column) =>
            column.key === "name" ? (
              <NameCell
                href={teamRowHref(row, linkScope)}
                icon={<TeamLogo logoUrl={row.logoUrl} name={row.name} size={24} />}
              >
                {row.name ?? "Unknown team"}
              </NameCell>
            ) : undefined
          }
          result={result}
          rowKey={(row, index) => row.teamId ?? `team-${index}`}
          rows={result.items}
          tab="teams"
        />
      );
  }
}

export type { TableControls as StatsTableControls };
