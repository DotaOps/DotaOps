"use client";

import Link from "next/link";
import { createContext, useContext, type ReactNode } from "react";

import { teamPagePath } from "@/lib/public-stats-paths";

interface TeamDirectory {
  pages: ReadonlyMap<string, string>;
  rosters: ReadonlySet<string>;
  showRoster: (id: string) => void;
}

export const OrganizerTeams = createContext<TeamDirectory | null>(null);

/** Organizer DTOs sometimes only include the team ID. Public pages use the slug supplied by the API. */
export function TournamentTeamLink({ teamId, slug, children, className = "td-team-link", rowLink }: Readonly<{
  teamId?: string | null;
  slug?: string | null;
  children: ReactNode;
  className?: string;
  rowLink?: boolean;
}>) {
  const directory = useContext(OrganizerTeams);
  const id = teamId?.toLowerCase();
  const href = directory && id ? directory.pages.get(id) : teamPagePath(slug);
  if (href) {
    return (
      <Link className={className} href={href} data-row-link={rowLink} prefetch={false}
        target={directory ? "_blank" : undefined} rel={directory ? "noopener" : undefined}>
        {children}
      </Link>
    );
  }
  if (id && directory?.rosters.has(id)) {
    return (
      <button type="button" className={className} data-row-link={rowLink} aria-haspopup="dialog"
        onClick={() => directory.showRoster(id)}>
        {children}
      </button>
    );
  }
  return <span className={className}>{children}</span>;
}
