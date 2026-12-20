"use client";

import { ArrowLeft } from "lucide-react";
import Link from "next/link";
import type { ReactNode } from "react";

import { detailErrorMessage } from "@/components/stats/detail/detail-errors";
import { DetailNotFoundPage } from "@/components/stats/detail/detail-not-found";
import { DetailError, DetailLoadingSkeleton } from "@/components/stats/detail/detail-parts";
import { DetailScopeBar } from "@/components/stats/detail/detail-scope-bar";
import type { DetailResource, DetailUrl } from "@/components/stats/detail/use-detail-page";
import type { AnalyticsResource } from "@/hooks/use-analytics-resource";
import type { DetailScopeCounts } from "@/lib/public-detail-data";
import { statsTablePath, type DetailKind, type DetailScope } from "@/lib/public-detail-scope";
import type { StatsFilterOptions } from "@/lib/public-stats-data";
import { classNames } from "@/lib/utils";

const TABLE_LABELS: Record<DetailKind, string> = {
  hero: "Hero stats",
  player: "Player stats",
  team: "Team stats"
};

/** The way back to the /stats table of the same kind, with the same scope. */
export function DetailBackLink({ kind, scope }: Readonly<{ kind: DetailKind; scope: DetailScope }>) {
  return (
    <nav aria-label="Breadcrumb" className="dt-crumbs">
      <Link className="dt-crumb-link" href={statsTablePath(kind, scope)}>
        <ArrowLeft aria-hidden="true" size={14} />
        {TABLE_LABELS[kind]}
      </Link>
    </nav>
  );
}

/**
 * The shell of a hero, player or team page. While a new scope loads, the last numbers stay on screen, marked as
 * loading; when it fails, the header and the games stay and the numbers give way to the error. A 404 in the browser
 * shows the not-found text (the server answers a real 404 when it already knows).
 */
export function DetailFrame<T>({
  renderBody,
  counts,
  filters,
  renderGames,
  renderHeader,
  kind,
  resource,
  url
}: Readonly<{
  renderBody: (data: T) => ReactNode;
  counts: (data: T) => DetailScopeCounts;
  filters: AnalyticsResource<StatsFilterOptions>;
  renderGames: (data: T) => ReactNode;
  renderHeader: (data: T) => ReactNode;
  kind: DetailKind;
  resource: DetailResource<T>;
  url: DetailUrl;
}>) {
  if (resource.missing) {
    return <DetailNotFoundPage kind={kind} />;
  }

  const shown = resource.data ?? resource.last;

  if (!shown) {
    if (resource.status === "error") {
      return (
        <div className="ui-page dt-page">
          <DetailError message={resource.error ?? detailErrorMessage(kind)(null)} onRetry={resource.reload} />
        </div>
      );
    }

    return <DetailLoadingSkeleton />;
  }

  const busy = resource.status === "loading";

  return (
    <div className="ui-page dt-page">
      {renderHeader(shown)}
      <DetailScopeBar
        busy={busy}
        counts={resource.data ? counts(resource.data) : null}
        filters={filters}
        kind={kind}
        navigate={url.navigate}
        rangeDropped={url.rangeDropped}
        state={url.state}
      />
      {resource.status === "error" ? (
        <DetailError message={resource.error ?? detailErrorMessage(kind)(null)} onRetry={resource.reload} />
      ) : (
        <div aria-busy={busy || undefined} className={classNames("dt-body", busy && "is-busy")}>
          {renderBody(shown)}
        </div>
      )}
      {renderGames(shown)}
    </div>
  );
}
