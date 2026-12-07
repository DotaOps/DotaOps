import Link from "next/link";

import { EmptyState } from "@/components/ui/ui";

export default function TournamentNotFound() {
  return (
    <div className="ui-page">
      <EmptyState
        action={<Link className="ui-button ui-button-ghost ui-button-sm" href="/turnirji">Tournaments</Link>}
        detail="Check the link or choose a public tournament from the list."
        title="Tournament not found"
      />
    </div>
  );
}
