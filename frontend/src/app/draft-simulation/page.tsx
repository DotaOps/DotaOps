import { DraftSimulationPage } from "@/components/draft-simulation-page";
import { getDraftHeroes, type DraftHeroesResponse } from "@/lib/draft-heroes";

export default async function DraftSimulationRoute() {
  return <DraftSimulationPage initialData={await loadInitialData()} />;
}

async function loadInitialData(): Promise<DraftHeroesResponse | null> {
  try {
    return await getDraftHeroes();
  } catch {
    // The client shows the error and a retry via the API route.
    return null;
  }
}
