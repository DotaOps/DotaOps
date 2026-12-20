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
import { HeroDetailPage } from "@/components/stats/detail/hero-detail-page";
import { getHeroDetail, type HeroDetail } from "@/lib/public-detail-data";
import { heroPageDescription, heroPageTitle } from "@/lib/public-detail-model";
import { detailScopeQuery, heroDetailApiPath, isDetailKey, parseDetailUrl } from "@/lib/public-detail-scope";

interface HeroRouteProps {
  params: Promise<{ slug: string }>;
  searchParams: Promise<DetailSearchParams>;
}

/** One request per page render: the metadata and the page share it (keyed by the slug and the canonical scope). */
const loadHero = cache(async (slug: string, scopeQuery: string): Promise<LoadedDetail<HeroDetail>> => {
  if (!isDetailKey("hero", slug)) {
    return MISSING_DETAIL;
  }

  return loadDetail(() => getHeroDetail(slug, parseDetailUrl(new URLSearchParams(scopeQuery))));
});

export async function generateMetadata({ params, searchParams }: HeroRouteProps): Promise<Metadata> {
  const { slug } = await params;
  const loaded = await loadHero(slug, detailScopeQuery(detailStateOf(await searchParams)));

  if (loaded.status === "found") {
    return { description: heroPageDescription(loaded.data), title: heroPageTitle(loaded.data) };
  }

  return { title: loaded.status === "missing" ? "Hero not found · DotaOps" : "Hero stats · DotaOps" };
}

/**
 * A public hero page, no login needed. A hero without a public trace (or an unknown or malformed slug) is a real 404;
 * any other failure is loaded again in the browser, which also shows the error. No loading.tsx here: a loading screen
 * above the page would start the response before the page knows the hero is missing, and the 404 would become 200.
 */
export default async function HeroRoute({ params, searchParams }: Readonly<HeroRouteProps>) {
  const { slug } = await params;
  const state = detailStateOf(await searchParams);
  const [loaded, filters] = await Promise.all([loadHero(slug, detailScopeQuery(state)), loadDetailFilters()]);

  if (loaded.status === "missing") {
    notFound();
  }

  const detail = loaded.status === "found" ? loaded.data : null;
  const games = await loadDetailGames(detail?.hero.id ? { heroId: detail.hero.id } : null, state);

  return (
    <Suspense fallback={<DetailLoadingSkeleton />}>
      <HeroDetailPage
        initial={{ detail: detail ? { data: detail, key: heroDetailApiPath(slug, state) } : null, filters, games }}
        key={slug}
        slug={slug}
      />
    </Suspense>
  );
}
