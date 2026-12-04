import { DraftSimulationPage, type DraftHeroesResponse } from "@/components/draft-simulation-page";
import { getDraftModelMetadata, listDraftHeroes } from "@/lib/draft-prediction";

export default function DraftSimulationRoute() {
  return <DraftSimulationPage initialData={loadInitialData()} />;
}

/** The model and hero list are local files cached in memory, so they render with the page. */
function loadInitialData(): DraftHeroesResponse | null {
  try {
    return { heroes: listDraftHeroes(), model: getDraftModelMetadata() };
  } catch {
    // The client shows the error and a retry via the API route.
    return null;
  }
}
