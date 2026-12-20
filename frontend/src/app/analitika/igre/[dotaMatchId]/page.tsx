import type { Metadata } from "next";
import { notFound, redirect } from "next/navigation";
import { cache } from "react";

import { OwnGamePage, OwnGameUnavailable } from "@/components/analytics/personal/own-game-page";
import { isGameNotFound } from "@/components/stats/game/game-errors";
import { getOwnGame, hasPublicPage } from "@/lib/own-game-data";
import type { PublicGame } from "@/lib/public-game-data";
import { gamePageTitle } from "@/lib/public-game-format";
import { isValidDotaMatchId } from "@/lib/public-game-parse";
import { publicGamePath } from "@/lib/public-games-model";
import { getServerProfile } from "@/lib/server-session";

interface OwnGameRouteProps {
  params: Promise<{ dotaMatchId: string }>;
}

type LoadedGame =
  | { game: PublicGame; status: "found" }
  | { status: "missing" }
  | { status: "failed" }
  | { signedIn: boolean; status: "unavailable" };

/** One request per page render: the metadata and the page share it. */
const loadGame = cache(async (dotaMatchId: string): Promise<LoadedGame> => {
  const profile = await getServerProfile();
  if (profile?.role !== "player") {
    return { signedIn: profile !== null, status: "unavailable" };
  }

  if (!isValidDotaMatchId(dotaMatchId)) {
    return { status: "missing" };
  }

  try {
    return { game: await getOwnGame(dotaMatchId), status: "found" };
  } catch (error) {
    return isGameNotFound(error) ? { status: "missing" } : { status: "failed" };
  }
});

export async function generateMetadata({ params }: OwnGameRouteProps): Promise<Metadata> {
  const { dotaMatchId } = await params;
  const loaded = await loadGame(dotaMatchId);

  return { title: loaded.status === "found" ? gamePageTitle(loaded.game) : "Your game · DotaOps" };
}

/**
 * A game the signed-in player played in (docs/reference/own-game-api.md). A game with a public page sends the player
 * there; a game they did not play in is a 404, the same as a missing one; any other failure is loaded again in the
 * browser, which also shows the error.
 */
export default async function OwnGameRoute({ params }: Readonly<OwnGameRouteProps>) {
  const { dotaMatchId } = await params;
  const loaded = await loadGame(dotaMatchId);

  if (loaded.status === "unavailable") {
    return <OwnGameUnavailable dotaMatchId={dotaMatchId} signedIn={loaded.signedIn} />;
  }

  if (loaded.status === "missing") {
    notFound();
  }

  if (loaded.status === "found" && hasPublicPage(loaded.game)) {
    redirect(publicGamePath(dotaMatchId));
  }

  return <OwnGamePage dotaMatchId={dotaMatchId} initial={loaded.status === "found" ? loaded.game : null} />;
}
