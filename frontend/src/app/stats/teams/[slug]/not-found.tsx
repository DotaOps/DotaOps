import { DetailNotFoundPage } from "@/components/stats/detail/detail-not-found";

import "@/components/stats/detail/detail.css";

/** A team that is unknown, private disbanded, or without public games or an approved registration (the API answers all of them with 404). */
export default function TeamNotFoundPage() {
  return <DetailNotFoundPage kind="team" />;
}
