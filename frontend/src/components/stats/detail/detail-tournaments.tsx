import {
  DetailSection,
  DetailTable,
  NameLink,
  TeamName,
  singleGroup,
  type DetailColumn
} from "@/components/stats/detail/detail-parts";
import type { DetailTournamentEntry } from "@/lib/public-detail-data";
import { detailDate, formatCount } from "@/lib/public-detail-model";
import type { DetailScope } from "@/lib/public-detail-scope";
import { rosterRoleLabel } from "@/lib/public-tournament-teams";

const STATUS_LABELS: Readonly<Record<string, string>> = {
  archived: "Finished",
  finished: "Finished",
  live: "Live",
  published: "Upcoming",
  registration: "Registration"
};

function TournamentTitle({ entry }: Readonly<{ entry: DetailTournamentEntry }>) {
  return <NameLink href={entry.slug ? `/turnirji/${encodeURIComponent(entry.slug)}` : null}>{entry.title}</NameLink>;
}

function statusCell(entry: DetailTournamentEntry) {
  const label = entry.status ? STATUS_LABELS[entry.status] ?? entry.status : "—";

  return <span className={entry.status === "live" ? "ui-pill ui-pill-accent" : "ui-pill"}>{label}</span>;
}

function columns(kind: "player" | "team", scope: DetailScope): DetailColumn<DetailTournamentEntry>[] {
  const tournament: DetailColumn<DetailTournamentEntry> = {
    key: "tournament",
    kind: "name",
    label: "Tournament",
    render: (entry) => <TournamentTitle entry={entry} />
  };
  const status: DetailColumn<DetailTournamentEntry> = {
    hide: "xs",
    key: "status",
    kind: "text",
    label: "Status",
    render: statusCell
  };
  const starts: DetailColumn<DetailTournamentEntry> = {
    hide: "sm",
    key: "starts",
    kind: "number",
    label: "Starts",
    render: (entry) => detailDate(entry.startsAt),
    title: "Start date (UTC)"
  };

  if (kind === "team") {
    return [
      tournament,
      status,
      starts,
      {
        key: "seed",
        kind: "number",
        label: "Seed",
        render: (entry) => (entry.seedNumber === null ? "—" : formatCount(entry.seedNumber))
      }
    ];
  }

  return [
    tournament,
    { hide: "xs", key: "team", kind: "name", label: "Team", render: (entry) => <TeamName scope={scope} team={entry.team} /> },
    { hide: "sm", key: "role", kind: "text", label: "Role", render: (entry) => rosterRoleLabel(entry.role) ?? "—" },
    status,
    starts
  ];
}

/**
 * The public tournaments of a team (its approved registrations) or a player (the approved rosters that list them),
 * newest first (38. Javne strani). Shown whatever the scope, so a team or player without imported games still shows
 * where they play.
 */
export function DetailTournaments({
  entries,
  kind,
  name,
  scope
}: Readonly<{ entries: readonly DetailTournamentEntry[]; kind: "player" | "team"; name: string; scope: DetailScope }>) {
  if (entries.length === 0) {
    return null;
  }

  return (
    <DetailSection
      count={`${formatCount(entries.length)} ${entries.length === 1 ? "tournament" : "tournaments"}`}
      description={
        kind === "team"
          ? "Public tournaments the team is registered in, newest first."
          : "Public tournaments with this player on the registered roster, newest first."
      }
      id="tournaments"
      title="Tournaments"
    >
      <DetailTable
        caption={`Tournaments of ${name}`}
        columns={columns(kind, scope)}
        groups={singleGroup(entries)}
        // A player can be on two teams' rosters in one tournament: one row each.
        rowKey={(entry, index) => `${entry.id}:${entry.team?.id ?? index}`}
      />
    </DetailSection>
  );
}
