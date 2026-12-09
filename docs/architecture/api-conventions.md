# API conventions

What every endpoint of the backend has in common. For the list of endpoints, see [the API index](../api/README.md).

> **Status:** current · **Verified:** 9 December 2026 against the code at `f24a113`

## Route groups

| Prefix | For | Needs |
| --- | --- | --- |
| `/api/public/...` | Pages that need no login | Nothing |
| `/api/me/...` | The signed-in user's own data | A signed-in user |
| `/api/organizer/...` | Running tournaments | `organizer` or `admin` |
| `/api/admin/...` | Admin tools | `admin` |
| `/api/teams`, `/api/tournaments`, `/api/profiles`, `/api/matches` | Shared resources | Reading is open; writing needs a role |

## Success

A response wraps its content in `data`. A list adds paging in `meta`.

```json
{
  "data": { "id": "…", "name": "Adriatic Ravens" }
}
```

Paging uses `page` (from 0) and `size`. The answer says `totalElements`, `totalPages`, `hasNext` and `hasPrevious`.

## Errors

Every error has the same shape.

```json
{
  "timestamp": "2026-12-09T10:15:30Z",
  "status": 409,
  "error": "Conflict",
  "code": "STALE_STATE",
  "message": "This match has changed since it was loaded; reload it and try again.",
  "path": "/api/organizer/matches/…/result"
}
```

| Status | `code` | When |
| --- | --- | --- |
| 400 | `BAD_REQUEST`, `VALIDATION_FAILED` | The request is malformed; `errors` lists the fields |
| 401 | `UNAUTHORIZED` | No valid sign-in |
| 403 | `FORBIDDEN` | The role or capability is missing |
| 404 | `RESOURCE_NOT_FOUND` | It does not exist, or the caller may not know that it exists |
| 409 | `CONFLICT`, `STALE_STATE`, `ACTIVE_TEAM_CONFLICT` | The action is not allowed in the current state |
| 429 | `RATE_LIMITED` | Too many requests |
| 503 | `PROVIDER_UNAVAILABLE` | OpenDota or Discord failed |
| 500 | `INTERNAL_ERROR` | Anything else; the message never contains internals |

## Conflicting changes

An organizer's action can say which version of the record it saw (`expectedUpdatedAt` or `expectedStatus`). If the
record changed in the meantime, the answer is `409 STALE_STATE` and nothing changes.
See [match-lifecycle.md](../reference/match-lifecycle.md).

## Request ids

Every response has an `X-Request-Id` header. A caller may send its own. The id appears in the logs, in the audit
log, and on any import or notification that the request queued.

## Rate limits

`/api/public/...` allows 600 requests per minute for each client address by default. The counters are in the
database, so the limit holds across backend instances.

## The contract

`docs/api/openapi.json` is generated from the code. A test fails when the file and the code differ.
See [The API contract is generated](../decisions/0010-generated-api-contract.md).

## Where to look

| What | Where |
| --- | --- |
| Envelope and paging | `common/api/ApiResponse.java`, `common/pagination/` |
| Error mapping | `common/error/GlobalExceptionHandler.java`, `ApiErrorCode.java`; every code: [Error codes](../reference/error-codes.md) |
| Request id | `common/audit/CorrelationIdFilter.java` |
| Rate limit | `common/security/PublicApiRateLimitInterceptor.java` |
| Tests | `GlobalExceptionHandlerTest`, `PublicApiRateLimitTest`, `OpenApiDocumentTest` |
