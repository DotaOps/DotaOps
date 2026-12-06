"use client";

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
    <Link className="ui-button ui-button-primary" href="/organizator?new=1">
      <Plus aria-hidden="true" size={16} />
      New tournament
    </Link>
  );
}
