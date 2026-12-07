import { notFound } from "next/navigation";
import { Suspense } from "react";

import { TournamentDetail } from "@/components/tournaments/tournament-detail";
import { TournamentsLoadingSkeleton } from "@/components/tournaments-loading-skeleton";
import { getPublicTournamentBySlug as getTournamentBySlug } from "@/lib/tournament-data";
import { getPublicTournamentAnalytics, type TournamentAnalyticsMetric } from "@/lib/analytics-data";
import { getPublicGroupsStandingsData, type PublicGroupsStandingsData } from "@/lib/tournament-group-data";
import { getPublicTournamentBracket, type TournamentBracket } from "@/lib/tournament-bracket-data";
import { getPublicTournamentMatches, type TournamentMatch } from "@/lib/tournament-match-data";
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
  const tournament = await getTournamentBySlug(slug);

  if (!tournament) {
    notFound();
  }

  // Resolve the public row before streaming so a missing tournament can still set HTTP 404.
  return (
    <Suspense fallback={<TournamentsLoadingSkeleton />}>
      <TournamentContent tournament={tournament} />
    </Suspense>
  );
}

async function TournamentContent({
  tournament
}: {
  tournament: NonNullable<Awaited<ReturnType<typeof getTournamentBySlug>>>;
}) {
  // Fetch everything in parallel; a failing source hides its tab instead of failing the page.
  const [groupsResult, bracketResult, matchesResult, analyticsResult, registrationResult] = await Promise.allSettled([
    getPublicGroupsStandingsData(tournament.id),
    getPublicTournamentBracket(tournament.id),
    getPublicTournamentMatches(tournament.id),
    getPublicTournamentAnalytics(tournament.id),
    getServerProfile().then((profile) => profile ? loadTournamentRegistrationContext(tournament, profile) : null)
  ]);

  const groups: PublicGroupsStandingsData = groupsResult.status === "fulfilled"
    ? groupsResult.value
    : { groups: [], standings: [] };
  const bracket: TournamentBracket | null = bracketResult.status === "fulfilled" ? bracketResult.value : null;
  const matches: TournamentMatch[] = matchesResult.status === "fulfilled" ? matchesResult.value : [];
  const analytics: TournamentAnalyticsMetric | null = analyticsResult.status === "fulfilled" ? analyticsResult.value : null;
  const loadErrors = [
    groupsResult.status === "rejected" ? "Standings." : null,
    bracketResult.status === "rejected" ? "Bracket." : null,
    matchesResult.status === "rejected" ? "Matches." : null
  ].filter((value): value is string => Boolean(value));

  return (
    <TournamentDetail
      analytics={analytics}
      initialBracket={bracket}
      initialGroups={groups}
      initialMatches={matches}
      initialRegistration={registrationResult.status === "fulfilled" ? registrationResult.value : undefined}
      loadErrors={loadErrors}
      referenceTime={tournamentReferenceTime()}
      tournament={tournament}
    />
  );
}
