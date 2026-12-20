"use client";

import { useEffect, useMemo, useState, type ReactNode } from "react";

import { OrganizerTeams } from "@/components/tournaments/tournament-team-link";
import { Modal } from "@/components/ui/modal";
import { getPublicStatsFilters } from "@/lib/public-stats-data";
import { teamPagePath } from "@/lib/public-stats-paths";
import type { TournamentRegistration } from "@/lib/tournament-registration-data";

/** A slug alone does not guarantee a team page. Only teams with public games appear in the stats catalog. */
export function OrganizerTeamDirectory({ registrations, children }: Readonly<{
  registrations: TournamentRegistration[] | null;
  children: ReactNode;
}>) {
  const [pages, setPages] = useState(new Map<string, string>());
  const [selected, showRoster] = useState<string | null>(null);
  const teams = useMemo(() => new Map(registrations?.map((row) => [row.teamId.toLowerCase(), row])), [registrations]);
  const team = selected ? teams.get(selected) : null;
  const directory = useMemo(() => ({ pages, rosters: new Set(teams.keys()), showRoster }), [pages, teams]);

  useEffect(() => {
    const controller = new AbortController();
    getPublicStatsFilters(controller.signal).then(({ teams }) => {
      if (controller.signal.aborted) return;
      const links = new Map<string, string>();
      for (const team of teams) {
        const path = teamPagePath(team.slug);
        if (path) links.set(team.id.toLowerCase(), path);
      }
      setPages(links);
    }).catch(() => {
      // The submitted roster remains available when public stats cannot be loaded.
    });
    return () => controller.abort();
  }, []);

  return (
    <OrganizerTeams.Provider value={directory}>
      {children}
      {team && (
        <Modal className="ui-backdrop" labelledBy="org-roster-title" onDismiss={() => showRoster(null)}>
          <div className="ui-card ui-dialog">
            <h2 className="ui-section-title" id="org-roster-title">{team.teamName}</h2>
            <p className="ui-muted">Tournament roster{team.captainNickname ? ` · Captain ${team.captainNickname}` : ""}</p>
            {team.members.length ? (
              <ul className="ui-list">
                {team.members.map((member) => (
                  <li key={member.id}>
                    <strong>{member.displayName || member.nickname}</strong>
                    <span className="ui-muted">{member.role?.replaceAll("_", " ")}{member.starter ? "" : " · Substitute"}</span>
                  </li>
                ))}
              </ul>
            ) : <p className="ui-muted">No roster was submitted for this team.</p>}
            <div className="ui-row ui-dialog-actions">
              <button data-initial-focus className="ui-button ui-button-quiet" onClick={() => showRoster(null)} type="button">
                Close
              </button>
            </div>
          </div>
        </Modal>
      )}
    </OrganizerTeams.Provider>
  );
}
