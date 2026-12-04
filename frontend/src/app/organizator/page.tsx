import { Suspense } from "react";

import { OrganizerLoading, OrganizerPage } from "@/components/organizer/organizer-page";

export default function OrganizerRoute() {
  return (
    <Suspense fallback={<OrganizerLoading />}>
      <OrganizerPage />
    </Suspense>
  );
}
