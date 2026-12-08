import { getApi } from "@/lib/api";
import {
  getDraftModelMetadata,
  getDraftSupportedHeroIds,
  listDraftHeroes,
  normalizeHeroName,
  type DraftHero
} from "@/lib/draft-prediction";
import { mapHeroCatalog } from "@/lib/hero-analytics-parse";

export interface DraftHeroesResponse {
  catalogStatus: "full" | "model-only";
  heroes: DraftHero[];
  model: ReturnType<typeof getDraftModelMetadata>;
}

export async function getDraftHeroes(): Promise<DraftHeroesResponse> {
  const model = getDraftModelMetadata();
  const modelHeroes = listDraftHeroes();
  const modelIcons = new Map(modelHeroes.map((hero) => [hero.id, hero.iconUrl]));
  const supportedIds = getDraftSupportedHeroIds();

  try {
    const catalog = mapHeroCatalog(await getApi<unknown>("/lookups/heroes", {
      cache: "force-cache",
      next: { revalidate: 3600 },
      signal: AbortSignal.timeout(8_000)
    }));
    const heroes: DraftHero[] = [];
    const seen = new Set<number>();

    for (const { dotaHeroId, iconUrl, name } of catalog) {
      if (dotaHeroId === null || !Number.isInteger(dotaHeroId) || dotaHeroId <= 0 || seen.has(dotaHeroId)) {
        continue;
      }

      seen.add(dotaHeroId);
      heroes.push({
        iconUrl: modelIcons.get(dotaHeroId) ?? iconUrl,
        id: dotaHeroId,
        name,
        normalizedName: normalizeHeroName(name),
        supportsPrediction: supportedIds.has(dotaHeroId)
      });
    }

    if (heroes.length > 0) {
      return { catalogStatus: "full", heroes, model };
    }
  } catch {
    // Keep supported drafts usable when the public catalog cannot be reached.
  }

  return { catalogStatus: "model-only", heroes: modelHeroes, model };
}
