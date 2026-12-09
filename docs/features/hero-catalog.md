# Hero catalog

Where hero, item, ability and patch names come from.

> **Status:** current · **Verified:** 9 December 2026 against the code at `f24a113`

## In short

- `heroes` mirrors OpenDota's hero list. Player rows point to it.
- The backend fills it by itself at startup. An admin can sync it by hand.
- `items`, `abilities` and `patches` are lookup tables for the game page.

## Heroes

| When | What happens |
| --- | --- |
| The backend starts, and the catalog is empty or older than 7 days | `HeroCatalogBootstrap` fetches the list from OpenDota |
| The fetch fails | A warning is logged; the backend starts anyway |
| An admin calls `POST /api/admin/heroes/sync` | The same sync runs at once |

The sync is idempotent by `dota_hero_id`: a second run changes nothing.

The answer of the admin sync has these fields. The values here are illustrative.

```json
{
  "data": {
    "syncedCount": 127,
    "insertedCount": 0,
    "updatedCount": 0,
    "unchangedCount": 127,
    "deactivatedDotaHeroIds": [],
    "duplicateDotaHeroIds": []
  }
}
```

## Items, abilities and patches

- They come from the OpenDota constants.
- The replay loader syncs them from the replay cache (`CatalogSyncService`).
- Game rows have no foreign key to them. An unknown id is kept and shown as unknown.

## Rules

- A hero that is missing from the catalog never stops an import. The player row keeps `dota_hero_id`.
- `GET /api/lookups/heroes` gives the list to any client, without a login.

## Where to look

| What | Where |
| --- | --- |
| Startup sync | `opendota/service/HeroCatalogBootstrap.java` |
| Sync | `opendota/service/HeroSyncService.java`, `opendota/web/HeroSyncController.java` |
| Other catalogs | `opendota/service/CatalogSyncService.java`, `OpenDotaConstantsCache.java` |
| Tests | `HeroSyncServiceTest`, `HeroCatalogBootstrapTest`, `HeroCatalogIntegrationTest`, `CatalogSyncServiceTest` |

Related: [Match import](match-import.md), [Admin tools](admin-tools.md).
