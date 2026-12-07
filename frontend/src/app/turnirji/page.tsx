import Link from "next/link";

import { OrganizerCreateTournamentLink } from "@/components/organizer-create-tournament-link";
import { TournamentList } from "@/components/tournaments/tournament-list";
import { EmptyState, PageHeader } from "@/components/ui/ui";
import { getPublicTournaments as getTournaments } from "@/lib/tournament-data";
import { tournamentReferenceTime } from "@/lib/tournament-phase";

import "@/components/tournaments/tournaments.css";

export const dynamic = "force-dynamic";

export default async function TournamentsPage() {
  let tournaments: Awaited<ReturnType<typeof getTournaments>> = [];
  let hasLoadError = false;

  try {
    tournaments = await getTournaments();
  } catch {
    hasLoadError = true;
  }

  return (
    <div className="ui-page ui-page-full">
      <PageHeader actions={<OrganizerCreateTournamentLink />} title="Tournaments" />

      {hasLoadError ? (
        <EmptyState
          action={
            <Link className="ui-button ui-button-ghost ui-button-sm" href="/turnirji">
              Try again
            </Link>
          }
          detail="The tournament list couldn't be loaded."
          title="Tournaments are unavailable right now."
        />
      ) : tournaments.length === 0 ? (
        <EmptyState
          detail="Published tournaments show up here."
          title="No tournaments yet."
        />
      ) : (
        <TournamentList referenceTime={tournamentReferenceTime()} tournaments={tournaments} />
      )}
    </div>
  );
}
