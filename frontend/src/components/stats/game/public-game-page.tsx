"use client";

import { GameBuilds } from "@/components/stats/game/game-builds";
import { GameDraft } from "@/components/stats/game/game-draft";
import { gameErrorMessage, isGameNotFound } from "@/components/stats/game/game-errors";
import { GameHeader } from "@/components/stats/game/game-header";
import { GameLaning } from "@/components/stats/game/game-laning";
import { GameLoadingSkeleton } from "@/components/stats/game/game-loading-skeleton";
import { GameNotFound, GamePlayerPagesContext } from "@/components/stats/game/game-parts";
import { GameScoreboard } from "@/components/stats/game/game-scoreboard";
import { GameTimeline } from "@/components/stats/game/game-timeline";
import { GameVision } from "@/components/stats/game/game-vision";
import { useAnalyticsResource } from "@/hooks/use-analytics-resource";
import { getPublicGame, publicGameApiPath, type PublicGame } from "@/lib/public-game-data";

// HeroIcon's styles live with the analytics page, TeamLogo's with /stats.
import "@/components/analytics/analytics.css";
import "@/components/stats/stats.css";
import "@/components/stats/game/game.css";

const SECTIONS = [
  { id: "draft", label: "Draft" },
  { id: "scoreboard", label: "Scoreboard" },
  { id: "timeline", label: "Timeline" },
  { id: "laning", label: "Laning" },
  { id: "builds", label: "Builds" },
  { id: "vision", label: "Vision" }
] as const;

/** What a PARTIAL game lacks, in one sentence. */
function partialNote(game: PublicGame) {
  return game.parsed
    ? "Partial data: this game was imported before the timeline, the builds and the kills at minute 10 were stored. Sections without data are marked Not parsed."
    : "Partial data: the replay of this game was not parsed, so only the scoreboard, the draft and the result are known. Sections without data are marked Not parsed.";
}

/**
 * The game page itself. With `own` (the player's own game page) it says that only they see it, and player names link
 * to no public player page.
 */
export function GameView({ game, own = false }: Readonly<{ game: PublicGame; own?: boolean }>) {
  return (
    <GamePlayerPagesContext.Provider value={!own}>
      <div className="ui-page ui-page-wide gm-page">
        <GameHeader game={game} own={own} />

        {own ? (
          <p className="ui-alert" role="note">
            Only you can see this page. The other players in the game are not named here.
          </p>
        ) : null}

        <GameSections game={game} />
      </div>
    </GamePlayerPagesContext.Provider>
  );
}

function GameSections({ game }: Readonly<{ game: PublicGame }>) {
  return (
    <>
      {game.state === "PARTIAL" ? (
        <p className="ui-alert gm-partial" role="note">
          {partialNote(game)}
        </p>
      ) : null}

      <nav aria-label="Sections of the game" className="gm-nav">
        {SECTIONS.map((section) => (
          <a className="gm-nav-link" href={`#${section.id}`} key={section.id}>
            {section.label}
          </a>
        ))}
      </nav>

      <GameDraft game={game} />
      <GameScoreboard game={game} />
      <GameTimeline game={game} />
      <GameLaning game={game} />
      <GameBuilds game={game} />
      <GameVision game={game} />
    </>
  );
}

/**
 * /stats/matches/[dotaMatchId]: one public game, no login needed (public analytics plan §5.3). The server loads the
 * game; when that fails for another reason than a missing game (backend unreachable from the server, rate limit), the
 * browser loads it again and shows the error.
 */
export function PublicGamePage({
  dotaMatchId,
  initial
}: Readonly<{ dotaMatchId: string; initial: PublicGame | null }>) {
  const key = publicGameApiPath(dotaMatchId);
  const resource = useAnalyticsResource<PublicGame | null>({
    enabled: true,
    errorMessage: gameErrorMessage,
    initial: initial ? { data: initial, key } : null,
    key,
    // A missing or private game is an answer, not an error.
    load: (signal) =>
      getPublicGame(dotaMatchId, signal).catch((error: unknown) => {
        if (isGameNotFound(error)) {
          return null;
        }

        throw error;
      })
  });

  if (resource.status === "success" && resource.data) {
    return <GameView game={resource.data} />;
  }

  if (resource.status === "success") {
    return (
      <div className="ui-page ui-page-wide gm-page">
        <GameNotFound />
      </div>
    );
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
