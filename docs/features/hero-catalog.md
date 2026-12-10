# Hero catalog

Where hero, item, ability and patch names come from.

> **Status:** current · **Verified:** 9 December 2026 against the code at `f24a113`

## In short

- `heroes` mirrors OpenDota's hero list. Player rows point to it.
- The backend fills it by itself at startup. An admin can sync it by hand.
- `items`, `abilities` and `patches` are lookup tables for the game page. The backend fills them at startup too.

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

- They come from the OpenDota constants (`/constants/items`, `item_ids`, `abilities`, `ability_ids`, `patch`).
- Both paths below save them through `CatalogSyncService`. The sync is idempotent by OpenDota id and never deletes a
  row.
- Game rows have no foreign key to them. An unknown id is kept and shown as unknown.

| When | What happens |
| --- | --- |
| The backend starts, and a catalog is empty | `CatalogBootstrap` fetches the five constants from OpenDota and syncs them |
| The backend starts, and OpenDota lists a patch the catalog does not have | The same sync runs: new items and abilities come with new patches |
| The backend starts, and the catalogs are up to date | Nothing is synced; the check costs one small request (`/constants/patch`) |
| The fetch fails | A warning is logged; the backend starts anyway and tries again at the next start |
| The replay loader runs | It syncs them from the replay cache, without calling OpenDota |

An item or ability that OpenDota adds between two patches stays unknown until the next patch. There is no admin
endpoint for these catalogs.

## Rules

- A hero that is missing from the catalog never stops an import. The player row keeps `dota_hero_id`.
- `GET /api/lookups/heroes` gives the list to any client, without a login.

## Where to look

| What | Where |
| --- | --- |
| Startup sync | `opendota/service/HeroCatalogBootstrap.java`, `opendota/service/CatalogBootstrap.java` |
| Sync | `opendota/service/HeroSyncService.java`, `opendota/web/HeroSyncController.java` |
| Other catalogs | `opendota/service/CatalogSyncService.java`, `OpenDotaConstantsCache.java` |
| Tests | `HeroSyncServiceTest`, `HeroCatalogBootstrapTest`, `HeroCatalogIntegrationTest`, `CatalogSyncServiceTest`, `CatalogBootstrapTest`, `CatalogBootstrapIntegrationTest` |

Related: [Match import](match-import.md), [Admin tools](admin-tools.md).
