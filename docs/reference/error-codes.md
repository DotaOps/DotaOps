# Error codes

Every code that the backend can answer with, and every code that an import can end with.

> **Status:** current · **Verified:** 9 December 2026 against the code at `36b959c`

## In short

- An API error has an HTTP status and a `code`. There are 11 codes.
- An import that fails keeps one of 8 codes of its own. These are stored on the import, not sent as an HTTP error.
- A message is for people and can change. A client should decide on `code`.

## The shape of an error

```json
{
  "timestamp": "2026-12-09T10:15:30Z",
  "status": 400,
  "error": "Bad Request",
  "code": "VALIDATION_FAILED",
  "message": "Request validation failed.",
  "path": "/api/teams",
  "errors": [
    { "field": "name", "message": "size must be between 2 and 80", "code": "Size" }
  ]
}
```

`errors` is present only when a field failed. Every response also carries the `X-Request-Id` header.

## API codes

| Status | `code` | When | What a client should do |
| --- | --- | --- | --- |
| 400 | `VALIDATION_FAILED` | A field, a query parameter or a path parameter is missing or has a wrong value | Show `errors` next to the fields |
| 400 | `BAD_REQUEST` | The body cannot be read, the method is not supported, or a rule of the request is broken | Show the message |
| 401 | `UNAUTHORIZED` | No sign-in, or an invalid or expired one | Sign in again |
| 403 | `FORBIDDEN` | The role or the capability is missing; a cookie write came from a foreign origin | Do not retry |
| 404 | `RESOURCE_NOT_FOUND` | The thing does not exist, or the caller may not know that it exists | Treat both the same |
| 409 | `CONFLICT` | The current state does not allow the action | Show the message |
| 409 | `STALE_STATE` | The record changed since the client loaded it | Reload, then ask the user again |
| 409 | `ACTIVE_TEAM_CONFLICT` | The player is already an active member of another team | Show the message |
| 429 | `RATE_LIMITED` | Too many requests from this client or user | Wait, then retry |
| 503 | `PROVIDER_UNAVAILABLE` | OpenDota or Discord did not answer a call that the request needed | Retry later |
| 500 | `INTERNAL_ERROR` | Anything else. The message never contains internals | Report the request id |

## Import codes

An import is queued by a request and processed later, so its failure is not an HTTP error. The code is stored in
`match_imports.error_code` and returned when the import is read.

| Code | Meaning | The worker |
| --- | --- | --- |
| `RATE_LIMITED` | OpenDota refused because of its rate limit | Retries |
| `PROVIDER_UNAVAILABLE` | OpenDota is down, or answered with an error that may pass | Retries |
| `PROVIDER_TIMEOUT` | OpenDota did not answer in time | Retries |
| `MATCH_NOT_FOUND` | OpenDota does not know the game | Fails |
| `INVALID_PROVIDER_RESPONSE` | The answer cannot be read or checked | Fails |
| `SIDE_RESOLUTION_FAILED` | The sides of a linked game cannot be decided | Fails; a pick by the organizer queues it again |
| `SIDE_CONFLICT` | The teams of the game are not the teams of the series | Fails |
| `PROCESSING_ABANDONED` | Claims kept expiring until the attempt limit | Fails |

`RATE_LIMITED` and `PROVIDER_UNAVAILABLE` exist in both lists. In the first they describe the request; in the
second, a background call to OpenDota.

## Rules

- A hidden import, notification or game answers `404`, not `403`, so an id never confirms that something exists.
- A check constraint on `match_imports.error_code` allows only the eight import codes.

## Where to look

| What | Where |
| --- | --- |
| API codes | `common/error/ApiErrorCode.java` |
| Mapping of exceptions to answers | `common/error/GlobalExceptionHandler.java`, the exception classes next to it |
| `401` and `403` raised by the security filter | `common/security/JsonAuthenticationEntryPoint.java`, `JsonAccessDeniedHandler.java` |
| Import codes | `opendota/domain/OpenDotaErrorCode.java` |
| Tests | `GlobalExceptionHandlerTest` |
| How imports fail and retry | [Failures and retries](../features/match-import-failures.md) |
| The envelope, paging and request ids | [API conventions](../architecture/api-conventions.md) |
