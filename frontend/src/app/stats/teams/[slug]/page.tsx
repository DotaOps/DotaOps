import type { Metadata } from "next";
import { notFound } from "next/navigation";
import { Suspense, cache } from "react";

import {
  MISSING_DETAIL,
  detailStateOf,
  loadDetail,
  loadDetailFilters,
  loadDetailGames,
  type DetailSearchParams,
  type LoadedDetail
} from "@/components/stats/detail/detail-load";
import { DetailLoadingSkeleton } from "@/components/stats/detail/detail-parts";
import { TeamDetailPage } from "@/components/stats/detail/team-detail-page";
import { getTeamDetail, type TeamDetail } from "@/lib/public-detail-data";
import { teamPageDescription, teamPageTitle } from "@/lib/public-detail-model";
import { detailScopeQuery, isDetailKey, parseDetailUrl, teamDetailApiPath } from "@/lib/public-detail-scope";

interface TeamRouteProps {
  params: Promise<{ slug: string }>;
  searchParams: Promise<DetailSearchParams>;
}

/** One request per page render: the metadata and the page share it (keyed by the slug and the canonical scope). */
const loadTeam = cache(async (slug: string, scopeQuery: string): Promise<LoadedDetail<TeamDetail>> => {
  if (!isDetailKey("team", slug)) {
    return MISSING_DETAIL;
  }

  return loadDetail(() => getTeamDetail(slug, parseDetailUrl(new URLSearchParams(scopeQuery))));
});

export async function generateMetadata({ params, searchParams }: TeamRouteProps): Promise<Metadata> {
  const { slug } = await params;
  const loaded = await loadTeam(slug, detailScopeQuery(detailStateOf(await searchParams)));

  if (loaded.status === "found") {
    return { description: teamPageDescription(loaded.data), title: teamPageTitle(loaded.data) };
  }

  return { title: loaded.status === "missing" ? "Team not found · DotaOps" : "Team stats · DotaOps" };
}

/**
 * A public team page, no login needed. A team without public games (or an unknown or malformed slug) is a real 404, so
 * a private team is never revealed; any other failure is loaded again in the browser. No loading.tsx here (see the hero
 * page).
 */
export default async function TeamRoute({ params, searchParams }: Readonly<TeamRouteProps>) {
  const { slug } = await params;
  const state = detailStateOf(await searchParams);
  const [loaded, filters] = await Promise.all([loadTeam(slug, detailScopeQuery(state)), loadDetailFilters()]);

  if (loaded.status === "missing") {
    notFound();
  }

  const detail = loaded.status === "found" ? loaded.data : null;
  const games = await loadDetailGames(detail?.team.id ? { teamId: detail.team.id } : null, state);

  return (
    <Suspense fallback={<DetailLoadingSkeleton />}>
      <TeamDetailPage
        initial={{ detail: detail ? { data: detail, key: teamDetailApiPath(slug, state) } : null, filters, games }}
        key={slug}
        slug={slug}
      />
    </Suspense>
  );
}
