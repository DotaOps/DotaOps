import type { Metadata } from "next";
import { notFound } from "next/navigation";
import { cache } from "react";

import { isGameNotFound } from "@/components/stats/game/game-errors";
import { PublicGamePage } from "@/components/stats/game/public-game-page";
import { getPublicGame, type PublicGame } from "@/lib/public-game-data";
import { gamePageDescription, gamePageTitle } from "@/lib/public-game-format";
import { isValidDotaMatchId } from "@/lib/public-game-parse";

interface GameRouteProps {
  params: Promise<{ dotaMatchId: string }>;
}

type LoadedGame = { game: PublicGame; status: "found" } | { status: "missing" } | { status: "failed" };

/** One request per page render: the metadata and the page share it. */
const loadGame = cache(async (dotaMatchId: string): Promise<LoadedGame> => {
  if (!isValidDotaMatchId(dotaMatchId)) {
    return { status: "missing" };
  }

  try {
    return { game: await getPublicGame(dotaMatchId), status: "found" };
  } catch (error) {
    return isGameNotFound(error) ? { status: "missing" } : { status: "failed" };
  }
});

export async function generateMetadata({ params }: GameRouteProps): Promise<Metadata> {
  const { dotaMatchId } = await params;
  const loaded = await loadGame(dotaMatchId);

  if (loaded.status === "found") {
    return { description: gamePageDescription(loaded.game), title: gamePageTitle(loaded.game) };
  }

  if (loaded.status === "missing") {
    return { title: "Game not found · DotaOps" };
  }

  return { title: `Game ${dotaMatchId} · DotaOps` };
}

/**
 * A public game, no login needed. A game that is missing or not public is a 404 (the API does not tell them apart); any
 * other failure is loaded again in the browser, which also shows the error.
 */
export default async function GameRoute({ params }: Readonly<GameRouteProps>) {
  const { dotaMatchId } = await params;
  const loaded = await loadGame(dotaMatchId);

  if (loaded.status === "missing") {
    notFound();
  }

  return <PublicGamePage dotaMatchId={dotaMatchId} initial={loaded.status === "found" ? loaded.game : null} />;
}
