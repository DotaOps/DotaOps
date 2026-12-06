import { DetailNotFoundPage } from "@/components/stats/detail/detail-not-found";

import "@/components/stats/detail/detail.css";

/** A profile that is unknown, private or has no public games (the API answers all of them with 404). */
export default function PlayerNotFoundPage() {
  return <DetailNotFoundPage kind="player" />;
}
