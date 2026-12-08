import type { Metadata } from "next";
import { notFound } from "next/navigation";
import { cache } from "react";

import { PublicSeriesPage } from "@/components/stats/series/public-series-page";
import { isSeriesNotFound } from "@/components/stats/series/series-errors";
import { getPublicSeries, type PublicSeries } from "@/lib/public-series-data";
import { seriesPageDescription, seriesPageTitle } from "@/lib/public-series-format";
import { isValidSeriesId } from "@/lib/public-series-parse";

interface SeriesRouteProps {
  params: Promise<{ matchId: string }>;
}

type LoadedSeries = { series: PublicSeries; status: "found" } | { status: "missing" } | { status: "failed" };

/** One request per page render: the metadata and the page share it. */
const loadSeries = cache(async (matchId: string): Promise<LoadedSeries> => {
  if (!isValidSeriesId(matchId)) {
    return { status: "missing" };
  }

  try {
    return { series: await getPublicSeries(matchId), status: "found" };
  } catch (error) {
    return isSeriesNotFound(error) ? { status: "missing" } : { status: "failed" };
  }
});

export async function generateMetadata({ params }: SeriesRouteProps): Promise<Metadata> {
  const { matchId } = await params;
  const loaded = await loadSeries(matchId);

  if (loaded.status === "found") {
    return { description: seriesPageDescription(loaded.series), title: seriesPageTitle(loaded.series) };
  }

  return { title: loaded.status === "missing" ? "Series not found · DotaOps" : "Series · DotaOps" };
}

/**
 * A public series (34. Implementiraj Match Analytics V1), no login needed. A series that is missing or not public is a
 * 404 (the API does not tell them apart); any other failure is loaded again in the browser, which shows the error.
 */
export default async function SeriesRoute({ params }: Readonly<SeriesRouteProps>) {
  const { matchId } = await params;
  const loaded = await loadSeries(matchId);

  if (loaded.status === "missing") {
    notFound();
  }

  return <PublicSeriesPage initial={loaded.status === "found" ? loaded.series : null} matchId={matchId} />;
}
