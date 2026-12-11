import { OwnGameNotFound } from "@/components/analytics/personal/own-game-page";

/** A game the player did not play in, or one that does not exist (the API answers both with 404). */
export default function OwnGameNotFoundPage() {
  return <OwnGameNotFound />;
}
