"use client";

import Link from "next/link";
import { useEffect, useId, useRef, useState } from "react";
import type { ReactNode, Ref } from "react";

import { rowNavigation } from "@/components/ui/row-navigation";
import { HeroIcon } from "@/components/analytics/hero-icon";
import { TeamLogo } from "@/components/stats/team-logo";
import type { DetailHeroRef, DetailPlayerRef, DetailTeamRef } from "@/lib/public-detail-data";
import type { DetailStatGroup } from "@/lib/public-detail-model";
import type { DetailScope } from "@/lib/public-detail-scope";
import { heroPagePath, playerPagePath, teamPagePath } from "@/lib/public-stats-paths";
import { classNames } from "@/lib/utils";

/** Screen-reader text. */
export function SrOnly({ children }: Readonly<{ children: ReactNode }>) {
  return <span className="dt-sr-only">{children}</span>;
}

/**
 * A page section with an anchor and a title. Each section is a size container, so its tables drop columns by the
 * section's own width (detail.css).
 */
export function DetailSection({
  busy = false,
  children,
  className,
  count,
  description,
  id,
  sectionRef,
  title
}: Readonly<{
  busy?: boolean;
  children: ReactNode;
  className?: string;
  /** A count next to the title, for example the number of games. */
  count?: string | null;
  description?: ReactNode;
  id: string;
  sectionRef?: Ref<HTMLElement>;
  title: string;
}>) {
  return (
    <section
      aria-busy={busy || undefined}
      aria-labelledby={`${id}-title`}
      className={classNames("dt-section", busy && "is-busy", className)}
      id={id}
      ref={sectionRef}
    >
      <div className="dt-section-head">
        <h2 className="ui-section-title" id={`${id}-title`}>
          {title}
        </h2>
        {count ? <span className="ui-pill dt-count">{count}</span> : null}
      </div>
      {description ? <p className="ui-section-desc dt-section-desc">{description}</p> : null}
      {children}
    </section>
  );
}

/** A short note in place of an empty list. */
export function EmptyNote({ children }: Readonly<{ children: ReactNode }>) {
  return <p className="ui-muted dt-empty-note">{children}</p>;
}

export function NameLink({
  children,
  href,
  icon,
  tone
}: Readonly<{ children: string; href: string | null; icon?: ReactNode; tone?: "muted" | "unlinked" }>) {
  const content = (
    <>
      {icon}
      <span className="dt-name-text" title={children}>
        {children}
      </span>
    </>
  );

  return href ? (
    <Link className="dt-name dt-name-link" href={href} prefetch={false}>
      {content}
    </Link>
  ) : (
    <span className={classNames("dt-name", tone && `is-${tone}`)}>{content}</span>
  );
}

/** A hero's icon and name, linked to its page with the scope; plain text for a hero without a slug. */
export function HeroName({
  hero,
  scope,
  size = 24
}: Readonly<{ hero: DetailHeroRef | null; scope: DetailScope; size?: number }>) {
  return (
    <NameLink
      href={heroPagePath(hero?.slug, scope)}
      icon={<HeroIcon iconUrl={hero?.iconUrl ?? null} name={hero?.name ?? null} size={size} />}
      tone={hero ? undefined : "muted"}
    >
      {hero?.name ?? "Unknown hero"}
    </NameLink>
  );
}

/** A player's public name, linked to their page with the scope; an unlinked player is plain text. */
export function PlayerName({ player, scope }: Readonly<{ player: DetailPlayerRef | null; scope: DetailScope }>) {
  if (!player) {
    return <NameLink href={null} tone="unlinked">Unlinked player</NameLink>;
  }

  return <NameLink href={playerPagePath(player.profileId, scope)}>{player.name ?? "Unnamed player"}</NameLink>;
}

/** A team's logo and name, linked to its page with the scope; plain text for a team without a slug. */
export function TeamName({
  scope,
  size = 20,
  team
}: Readonly<{ scope: DetailScope; size?: number; team: DetailTeamRef | null }>) {
  if (!team) {
    return <NameLink href={null} tone="muted">No team</NameLink>;
  }

  return (
    <NameLink
      href={teamPagePath(team.slug, scope)}
      icon={<TeamLogo logoUrl={team.logoUrl} name={team.name} size={size} />}
    >
      {team.name ?? "Unknown team"}
    </NameLink>
  );
}

/** The numbers of a page: large tiles first, then compact lists of label and value. */
export function StatGroups({ dimmed = false, groups }: Readonly<{ dimmed?: boolean; groups: readonly DetailStatGroup[] }>) {
  return (
    <div className={classNames("dt-numbers", dimmed && "is-small-sample")}>
      {groups.map((group) =>
        group.layout === "tiles" ? (
          <dl aria-label={group.title} className="dt-tiles" key={group.id}>
            {group.stats.map((entry) => (
              <div className="dt-tile" key={entry.key} title={entry.hint}>
                <dt>{entry.label}</dt>
                <dd>
                  <span className="dt-tile-value">{entry.value}</span>
                  {entry.sub ? <span className="dt-tile-sub">{entry.sub}</span> : null}
                </dd>
              </div>
            ))}
          </dl>
        ) : (
          <div className="dt-facts-group" key={group.id}>
            <h3 className="dt-mini-title" id={`dt-facts-${group.id}`}>
              {group.title}
            </h3>
            <dl aria-labelledby={`dt-facts-${group.id}`} className="dt-facts">
              {group.stats.map((entry) => (
                <div key={entry.key} title={entry.hint}>
                  <dt>{entry.label}</dt>
                  <dd>{entry.value}</dd>
                </div>
              ))}
            </dl>
          </div>
        )
      )}
    </div>
  );
}

export interface DetailColumn<Row> {
  /** Extra class on the header and the cells (widths). */
  className?: string;
  /** Dims this column's cells of a row (a small sample of only some values), on top of `small` for the whole row. */
  dim?: (row: Row) => boolean;
  /** Drops the column when its section is under 600 (`md`), 460 (`sm`) or 360px (`xs`); `lg` (900px) is for games. */
  hide?: "lg" | "md" | "sm" | "xs";
  key: string;
  /** `name`: a name that takes a share of the width and is cut with an ellipsis. */
  kind: "name" | "number" | "text";
  label: ReactNode;
  render: (row: Row) => ReactNode;
  /** The header's full name. */
  title?: string;
}

export interface DetailRowGroup<Row> {
  key: string;
  rows: readonly Row[];
  /** A heading row above the group; `null` for none. */
  title: string | null;
}

function cellClass<Row>(column: DetailColumn<Row>) {
  return classNames(
    column.kind === "number" && "ui-num",
    column.kind === "name" && "dt-name-col",
    column.hide && `dt-hide-${column.hide}`,
    column.className
  );
}

/**
 * The scroll area of a long list: the scrollbar's track starts below the sticky header (detail.css), whose height
 * changes when labels wrap.
 */
function useHeadHeight(enabled: boolean) {
  const ref = useRef<HTMLElement | null>(null);

  useEffect(() => {
    const wrap = ref.current;
    const head = wrap?.querySelector("thead");

    if (!enabled || !wrap || !head || typeof ResizeObserver === "undefined") {
      return;
    }

    const observer = new ResizeObserver(() => {
      wrap.style.setProperty("--dt-head-height", `${Math.ceil(head.getBoundingClientRect().height)}px`);
    });
    observer.observe(head);
    return () => observer.disconnect();
  }, [enabled]);

  return ref;
}

/**
 * A table that never scrolls sideways: columns drop out by the section's width and names are cut with an ellipsis. A
 * long list (`scroll`) scrolls down inside its own area. Rows under five games (`small`) are dimmed, as in /stats.
 */
export function DetailTable<Row>({
  caption,
  columns,
  groups,
  rowKey,
  scroll = false,
  small
}: Readonly<{
  caption: string;
  columns: readonly DetailColumn<Row>[];
  groups: readonly DetailRowGroup<Row>[];
  rowKey: (row: Row, index: number) => string;
  scroll?: boolean;
  small?: (row: Row) => boolean;
}>) {
  const tableId = useId();
  const [expanded, setExpanded] = useState(false);
  const constrained = scroll && !expanded;
  const wrapRef = useHeadHeight(constrained);

  return (
    <>
      {scroll ? (
        <button
          aria-controls={tableId}
          aria-expanded={expanded}
          className="ui-button ui-button-ghost ui-button-sm dt-toggle-rows"
          onClick={() => setExpanded((open) => !open)}
          type="button"
        >
          {expanded ? "Collapse rows" : "Show all rows"}
        </button>
      ) : null}
      <section
        aria-label={scroll ? caption : undefined}
        className={classNames("dt-table-wrap", constrained && "is-scroll")}
        ref={wrapRef}
        id={tableId}
      >
        <table className="ui-table dt-table">
          <caption className="dt-sr-only">{caption}</caption>
          <thead>
            <tr>
              {columns.map((column) => (
                <th className={cellClass(column)} key={column.key} scope="col" title={column.title}>
                  {column.label}
                </th>
              ))}
            </tr>
          </thead>
          {groups.map((group) => (
            <tbody key={group.key}>
              {group.title ? (
                <tr className="dt-group-row">
                  <th colSpan={columns.length} scope="colgroup">
                    {group.title}
                  </th>
                </tr>
              ) : null}
              {group.rows.map((row, index) => (
                <tr {...rowNavigation} className={classNames(small?.(row) && "is-small-sample")} key={rowKey(row, index)}>
                  {columns.map((column, columnIndex) => (
                    <td
                      className={classNames(cellClass(column), column.dim?.(row) && "is-dim")}
                      data-row-link={columnIndex === 0 ? "" : undefined}
                      key={column.key}
                    >
                      {column.render(row)}
                    </td>
                  ))}
                </tr>
              ))}
            </tbody>
          ))}
        </table>
      </section>
    </>
  );
}

/** One group without a heading: the common case. */
export function singleGroup<Row>(rows: readonly Row[]): DetailRowGroup<Row>[] {
  return [{ key: "rows", rows, title: null }];
}

export function DetailError({ message, onRetry }: Readonly<{ message: string; onRetry: () => void }>) {
  return (
    <p className="ui-alert ui-alert-error dt-error" role="alert">
      {message}{" "}
      <button className="ui-button ui-button-quiet ui-button-sm" onClick={onRetry} type="button">
        Try again
      </button>
    </p>
  );
}

/** Mirrors a detail page (header, scope, numbers, a table) so it doesn't jump when the data arrives. */
export function DetailLoadingSkeleton() {
  return (
    <div aria-busy="true" aria-label="Loading the page" className="ui-page dt-page">
      <output className="ui-sr-only">Loading the page</output>
      <div aria-hidden="true" className="dt-skeleton">
        <span className="ui-bone dt-bone-crumbs" />
        <span className="ui-bone dt-bone-title" />
        <span className="ui-bone dt-bone-scope" />
        <span className="ui-bone dt-bone-numbers" />
        <span className="ui-bone dt-bone-table" />
      </div>
    </div>
  );
}
