import { Suspense } from "react";

import { AnalyticsPage } from "@/components/analytics/analytics-page";
import { PageHeader } from "@/components/ui/ui";
import {
  analyticsFiltersKey,
  parseAnalyticsUrl,
  playerTabFrom,
  resolveAnalyticsFilters,
  type SearchParamReader
} from "@/lib/analytics-url-state";
import { getPersonalAnalyticsSnapshot, getPersonalRecentForm } from "@/lib/personal-analytics-data";
import { getServerProfile } from "@/lib/server-session";

type SearchParams = Record<string, string | string[] | undefined>;

interface AnalyticsRouteProps {
  searchParams?: Promise<SearchParams>;
}

export default async function AnalyticsRoute({ searchParams }: Readonly<AnalyticsRouteProps>) {
  const params = readerOf((await searchParams) ?? {});
  const profile = await getServerProfile();
  const initialMe = profile?.role === "player" && profile.profileId ? await loadInitialMe(params) : null;

  return (
    <Suspense fallback={<AnalyticsFallback />}>
      <AnalyticsPage initialMe={initialMe} initialProfile={profile ?? undefined} key={profile?.profileId ?? "unresolved"} />
    </Suspense>
  );
}

function AnalyticsFallback() {
  return (
    <div className="ui-page ui-page-wide an-page">
      <PageHeader title="Analytics" />
    </div>
  );
}

function readerOf(params: SearchParams): SearchParamReader {
  return {
    get: (name) => {
      const value = params[name];
      if (typeof value === "string") return value;
      return Array.isArray(value) ? (value[0] ?? null) : null;
    }
  };
}

/**
 * Snapshot and recent form for the Me tab, each on its own: a failed part is null and the browser loads it. Links
 * with local times are left to the browser, which knows the viewer's time zone.
 */
async function loadInitialMe(params: SearchParamReader) {
  const url = parseAnalyticsUrl(params, false);

  if (url.hasLocalTimes || playerTabFrom(url.rawTab, url.selectedHeroId) !== "me") {
    return null;
  }

  const filters = resolveAnalyticsFilters(url.filters, Date.now(), { includeTeamAndTournament: true });
  const [snapshot, form] = await Promise.all([
    getPersonalAnalyticsSnapshot(filters).catch(() => null),
    getPersonalRecentForm(filters).catch(() => null)
  ]);

  return { form, key: analyticsFiltersKey(url.filters), snapshot };
}
