# Match import: settings

The environment variables that change how imports run. Part of [Match import](match-import.md).

> **Status:** current · **Verified:** 9 December 2026 against `backend/src/main/resources/application.properties`

Every variable has a default. Set one only to change the behavior.

## Worker

| Variable | Default | Meaning |
| --- | --- | --- |
| `DOTAOPS_IMPORT_WORKER_ENABLED` | `true` | Whether the worker polls |
| `DOTAOPS_IMPORT_WORKER_POLL_INTERVAL` | `5s` | Time between two polls |
| `DOTAOPS_IMPORT_WORKER_BATCH_SIZE` | `5` | Most imports in one poll |
| `DOTAOPS_IMPORT_WORKER_LEASE` | `2m` | How long a claim holds an import |
| `DOTAOPS_IMPORT_WORKER_MAX_ATTEMPTS` | `5` | Attempts before an import fails for good |
| `DOTAOPS_IMPORT_WORKER_RETRY_BACKOFF` | `30s` | First retry delay |
| `DOTAOPS_IMPORT_WORKER_MAX_RETRY_BACKOFF` | `30m` | Longest retry delay |
| `DOTAOPS_IMPORT_WORKER_MIN_REQUEST_INTERVAL` | `1s` | Smallest gap between two requests to OpenDota |

## Source and storage

| Variable | Default | Meaning |
| --- | --- | --- |
| `DOTAOPS_IMPORT_PAYLOAD_SOURCE` | `live` | `live` reads OpenDota; `cache` reads the replay cache and makes no network call |
| `DOTAOPS_REPLAY_CACHE_DIR` | `../replay-cache` | Folder of the replay cache |
| `DOTAOPS_IMPORT_RAW_RETENTION` | `full` | `full` keeps the raw payload; `stub` keeps only its origin |
| `OPENDOTA_API_KEY` | empty | Optional key for OpenDota. It stays on the server |

## Parse requests

| Variable | Default | Meaning |
| --- | --- | --- |
| `DOTAOPS_IMPORT_PARSE_ENABLED` | `true` | Whether the worker asks OpenDota to parse recent games |
| `DOTAOPS_IMPORT_PARSE_REPLAY_WINDOW` | `7d` | How recent a game must be |
| `DOTAOPS_IMPORT_PARSE_CHECK_INTERVAL` | `1m` | Time between two checks |
| `DOTAOPS_IMPORT_PARSE_MAX_CHECKS` | `10` | Checks before the basic data is stored |

## Related jobs

| Variable | Default | Meaning |
| --- | --- | --- |
| `DOTAOPS_HERO_BOOTSTRAP_ENABLED` | `true` | Hero catalog sync at startup |
| `DOTAOPS_HERO_BOOTSTRAP_MAX_AGE` | `7d` | Age after which the catalog is synced again |
| `DOTAOPS_CATALOG_BOOTSTRAP_ENABLED` | `true` | Item, ability and patch catalog sync at startup |
| `DOTAOPS_ANALYTICS_REFRESH_AUTO_AFTER_IMPORT` | `false` | Refresh the old materialized views after an import |

Tests and the replay loader turn the worker off and run the processor themselves.

Related: [Failures and retries](match-import-failures.md), [Stored game data](match-import-data.md),
[hosted-demo.md](../how-to/hosted-demo.md) for the settings of the hosted demo.
