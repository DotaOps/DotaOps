"use client";

import { NEW_TOURNAMENT_HREF } from "@/lib/organizer-links";
import { Plus } from "lucide-react";
import Link from "next/link";

import { useCurrentUserProfile } from "@/components/current-user-profile-context";
import { isOrganizerRole } from "@/lib/route-access";

export function OrganizerCreateTournamentLink() {
  const profile = useCurrentUserProfile();

  if (!isOrganizerRole(profile?.role)) {
    return null;
  }

  return (
    <Link className="ui-button ui-button-primary" href={NEW_TOURNAMENT_HREF}>
      <Plus aria-hidden="true" size={16} />
      New tournament
    </Link>
  );
}
