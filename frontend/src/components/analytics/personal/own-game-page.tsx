"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import { useEffect } from "react";

import { gameErrorMessage, isGameNotFound } from "@/components/stats/game/game-errors";
import { GameLoadingSkeleton } from "@/components/stats/game/game-loading-skeleton";
import { GameView } from "@/components/stats/game/public-game-page";
import { EmptyState } from "@/components/ui/ui";
import { useAnalyticsResource } from "@/hooks/use-analytics-resource";
import { ApiRequestError } from "@/lib/api";
import { getOwnGame, hasPublicPage, ownGameApiPath, ownGamePath } from "@/lib/own-game-data";
import type { PublicGame } from "@/lib/public-game-data";
import { publicGamePath } from "@/lib/public-games-model";

import "@/components/stats/game/game.css";

function ownGameErrorMessage(error: unknown) {
  if (error instanceof ApiRequestError && error.status === 401) {
    return "Your session has ended. Log in again to see your game.";
  }

  return gameErrorMessage(error);
}

/** The game is not one the player played in, or it does not exist (the API answers both with 404). */
export function OwnGameNotFound() {
  return (
    <div className="ui-page ui-page-wide gm-page">
      <EmptyState
        action={
          <Link className="ui-button ui-button-ghost ui-button-sm" href="/analitika">
            Open your analytics
          </Link>
        }
        detail="This page shows games you played in. Open one from Recent matches or Your imports in your analytics."
        title="This isn't one of your games, or it doesn't exist."
      />
    </div>
  );
}

/**
 * For a visitor or another role than player: own game pages need a player account. The app shell already sends a
 * visitor to the sign-in page; this is what the server renders before it does.
 */
export function OwnGameUnavailable({ dotaMatchId, signedIn }: Readonly<{ dotaMatchId: string; signedIn: boolean }>) {
  const loginHref = `/login?next=${encodeURIComponent(ownGamePath(dotaMatchId))}`;

  return (
    <div className="ui-page ui-page-wide gm-page">
      <EmptyState
        action={
          <Link className="ui-button ui-button-primary ui-button-sm" href={signedIn ? "/stats" : loginHref}>
            {signedIn ? "Open public stats" : "Log in"}
          </Link>
        }
        detail={
          signedIn
            ? "Pages of your own games are for player accounts. Games of public tournaments are on the public stats pages."
            : "Log in with your player account to see the games you played in."
        }
        title={signedIn ? "Your games are for player accounts." : "Log in to see your game."}
      />
    </div>
  );
}

/**
 * /analitika/igre/[dotaMatchId]: a game the signed-in player played in, their imports outside a tournament included
 * (docs/reference/own-game-api.md). The server loads the game; when that fails for another reason than a missing game,
 * the browser loads it again. A game that also has a public page sends the player there.
 */
export function OwnGamePage({ dotaMatchId, initial }: Readonly<{ dotaMatchId: string; initial: PublicGame | null }>) {
  const router = useRouter();
  const key = ownGameApiPath(dotaMatchId);
  const resource = useAnalyticsResource<PublicGame | null>({
    enabled: true,
    errorMessage: ownGameErrorMessage,
    initial: initial ? { data: initial, key } : null,
    key,
    // A game the player did not play in is an answer, not an error.
    load: (signal) =>
      getOwnGame(dotaMatchId, signal).catch((error: unknown) => {
        if (isGameNotFound(error)) {
          return null;
        }

        throw error;
      })
  });
  const game = resource.status === "success" ? resource.data : null;
  const publicPage = game !== null && hasPublicPage(game);

  useEffect(() => {
    if (publicPage) {
      router.replace(publicGamePath(dotaMatchId));
    }
  }, [dotaMatchId, publicPage, router]);

  if (game && !publicPage) {
    return <GameView game={game} own />;
  }

  if (resource.status === "success" && !game) {
    return <OwnGameNotFound />;
  }

  if (resource.status === "error") {
    return (
      <div className="ui-page ui-page-wide gm-page">
        <p className="ui-alert ui-alert-error gm-error" role="alert">
          {resource.error}{" "}
          <button className="ui-button ui-button-quiet ui-button-sm" onClick={resource.reload} type="button">
            Try again
          </button>
        </p>
      </div>
    );
  }

  return <GameLoadingSkeleton />;
}
