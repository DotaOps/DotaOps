import { notFound } from "next/navigation";
import { Suspense } from "react";

import { TournamentDetail } from "@/components/tournaments/tournament-detail";
import { TournamentsLoadingSkeleton } from "@/components/tournaments-loading-skeleton";
import { getPublicTournamentPageBySlug, type PublicTournamentPage } from "@/lib/tournament-data";
import { getPublicTournamentAnalytics, type TournamentAnalyticsMetric } from "@/lib/analytics-data";
import { getPublicTournamentStandings, type PublicGroupsStandingsData } from "@/lib/tournament-group-data";
import { getPublicTournamentBracket, type TournamentBracket } from "@/lib/tournament-bracket-data";
import { tournamentReferenceTime } from "@/lib/tournament-phase";
import { loadTournamentRegistrationContext } from "@/lib/tournament-registration-context";
import { getServerProfile } from "@/lib/server-session";

interface TournamentDetailPageProps {
  params: Promise<{
    slug: string;
  }>;
}

export const dynamic = "force-dynamic";

export default async function TournamentDetailPage({ params }: TournamentDetailPageProps) {
  const { slug } = await params;
  const page = await getPublicTournamentPageBySlug(slug);

  if (!page) {
    notFound();
  }

  // Resolve the public row before streaming so a missing tournament can still set HTTP 404.
  return (
    <Suspense fallback={<TournamentsLoadingSkeleton />}>
      <TournamentContent page={page} />
    </Suspense>
  );
}

async function TournamentContent({ page }: Readonly<{ page: PublicTournamentPage }>) {
  const { tournament } = page;
  // The detail already carried the groups and the schedule (#168). Fetch the rest in parallel; a failing source hides
  // its tab instead of failing the page.
  const [standingsResult, bracketResult, analyticsResult, registrationResult] = await Promise.allSettled([
    getPublicTournamentStandings(tournament.id),
    getPublicTournamentBracket(tournament.id),
    getPublicTournamentAnalytics(tournament.id),
    getServerProfile().then((profile) => profile ? loadTournamentRegistrationContext(tournament, profile) : null)
  ]);

  const groups: PublicGroupsStandingsData = {
    groups: page.groups,
    standings: standingsResult.status === "fulfilled" ? standingsResult.value : []
  };
  const bracket: TournamentBracket | null = bracketResult.status === "fulfilled" ? bracketResult.value : null;
  const analytics: TournamentAnalyticsMetric | null = analyticsResult.status === "fulfilled" ? analyticsResult.value : null;
  const loadErrors = [
    standingsResult.status === "rejected" ? "Standings." : null,
    bracketResult.status === "rejected" ? "Bracket." : null
  ].filter((value): value is string => Boolean(value));

  return (
    <TournamentDetail
      analytics={analytics}
      initialBracket={bracket}
      initialGroups={groups}
      initialMatches={page.matches}
      initialTeams={page.teams}
      initialRegistration={registrationResult.status === "fulfilled" ? registrationResult.value : undefined}
      loadErrors={loadErrors}
      referenceTime={tournamentReferenceTime()}
      tournament={tournament}
    />
  );
}
