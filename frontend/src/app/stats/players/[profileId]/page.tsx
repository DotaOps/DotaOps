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
import { PlayerDetailPage } from "@/components/stats/detail/player-detail-page";
import { getPlayerDetail, type PlayerDetail } from "@/lib/public-detail-data";
import { playerPageDescription, playerPageTitle } from "@/lib/public-detail-model";
import { detailScopeQuery, isDetailKey, parseDetailUrl, playerDetailApiPath } from "@/lib/public-detail-scope";

interface PlayerRouteProps {
  params: Promise<{ profileId: string }>;
  searchParams: Promise<DetailSearchParams>;
}

/** One request per page render: the metadata and the page share it (keyed by the profile id and the canonical scope). */
const loadPlayer = cache(async (profileId: string, scopeQuery: string): Promise<LoadedDetail<PlayerDetail>> => {
  if (!isDetailKey("player", profileId)) {
    return MISSING_DETAIL;
  }

  return loadDetail(() => getPlayerDetail(profileId, parseDetailUrl(new URLSearchParams(scopeQuery))));
});

export async function generateMetadata({ params, searchParams }: PlayerRouteProps): Promise<Metadata> {
  const { profileId } = await params;
  const loaded = await loadPlayer(profileId.toLowerCase(), detailScopeQuery(detailStateOf(await searchParams)));

  if (loaded.status === "found") {
    return { description: playerPageDescription(loaded.data), title: playerPageTitle(loaded.data) };
  }

  return { title: loaded.status === "missing" ? "Player not found · DotaOps" : "Player stats · DotaOps" };
}

/**
 * A public player page, no login needed: the public name and the player's public tournament games. A profile without
 * public games (or an unknown or malformed id) is a real 404, so a private profile is never revealed; any other failure
 * is loaded again in the browser. No loading.tsx here (see the hero page).
 */
export default async function PlayerRoute({ params, searchParams }: Readonly<PlayerRouteProps>) {
  const profileId = (await params).profileId.toLowerCase();
  const state = detailStateOf(await searchParams);
  const filter = isDetailKey("player", profileId) ? { profileId } : null;
  // The games list needs only the profile id, so all three load at once.
  const [loaded, filters, games] = await Promise.all([
    loadPlayer(profileId, detailScopeQuery(state)),
    loadDetailFilters(),
    loadDetailGames(filter, state)
  ]);

  if (loaded.status === "missing") {
    notFound();
  }

  return (
    <Suspense fallback={<DetailLoadingSkeleton />}>
      <PlayerDetailPage
        initial={{
          detail: loaded.status === "found" ? { data: loaded.data, key: playerDetailApiPath(profileId, state) } : null,
          filters,
          games
        }}
        key={profileId}
        profileId={profileId}
      />
    </Suspense>
  );
}
