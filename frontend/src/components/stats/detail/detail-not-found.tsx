import Link from "next/link";

import { EmptyState } from "@/components/ui/ui";
import type { DetailKind } from "@/lib/public-detail-scope";

const TEXT: Record<DetailKind, { detail: string; table: string; tableHref: string; title: string }> = {
  hero: {
    detail: "A hero has a page once it was picked or banned in a game of a public tournament. Check the link, or find the hero in the stats.",
    table: "Hero stats",
    tableHref: "/stats",
    title: "This hero has no public games."
  },
  player: {
    detail: "A player has a page once they are on an approved roster of a public tournament or played one of its games with a linked profile. Check the link, or find the player in the stats.",
    table: "Player stats",
    tableHref: "/stats?tab=players",
    title: "This player has no public page."
  },
  team: {
    detail: "A team has a page once it is approved for a public tournament or played one of its games, and as long as it is not disbanded. Check the link, or find the team in the stats.",
    table: "Team stats",
    tableHref: "/stats?tab=teams",
    title: "This team has no public page."
  }
};

/**
 * A hero, player or team without a public page: unknown, or with no game in a public tournament (for a player or a
 * team, nor an approved registration in one; a disbanded team has none). The API answers all of them with 404, so a
 * private profile or team is never revealed.
 */
export function DetailNotFound({ kind }: Readonly<{ kind: DetailKind }>) {
  const text = TEXT[kind];

  return (
    <EmptyState
      action={
        <div className="ui-row">
          <Link className="ui-button ui-button-ghost ui-button-sm" href={text.tableHref}>
            {text.table}
          </Link>
          <Link className="ui-button ui-button-quiet ui-button-sm" href="/stats?tab=matches">
            Public games
          </Link>
        </div>
      }
      detail={text.detail}
      title={text.title}
    />
  );
}

/** The whole page of a missing hero, player or team. */
export function DetailNotFoundPage({ kind }: Readonly<{ kind: DetailKind }>) {
  return (
    <div className="ui-page dt-page">
      <DetailNotFound kind={kind} />
    </div>
  );
}
