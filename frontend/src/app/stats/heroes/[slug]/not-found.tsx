import { DetailNotFoundPage } from "@/components/stats/detail/detail-not-found";

import "@/components/stats/detail/detail.css";

/** A hero that is unknown or has no public games (the API answers both with 404). */
export default function HeroNotFoundPage() {
  return <DetailNotFoundPage kind="hero" />;
}
