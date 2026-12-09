# Match import: failures and retries

What the import worker does when a step fails. Part of [Match import](match-import.md).

> **Status:** current · **Verified:** 9 December 2026 against the code at `f24a113`

## In short

- A failure that may pass is retried later, with a growing delay.
- A failure that cannot pass ends the import with an `error_code`.
- A failed import can always be queued again by hand.

## Error codes

| `error_code` | Meaning | What the worker does |
| --- | --- | --- |
| `RATE_LIMITED` | OpenDota refused because of its rate limit | Retries |
| `PROVIDER_UNAVAILABLE` | OpenDota is unavailable or answered with an error that may pass | Retries |
| `PROVIDER_TIMEOUT` | OpenDota did not answer in time | Retries |
| `MATCH_NOT_FOUND` | OpenDota does not know the game, or the cache has no file for it | Fails |
| `INVALID_PROVIDER_RESPONSE` | The response cannot be read or checked | Fails |
| `SIDE_RESOLUTION_FAILED` | The sides of a linked game cannot be decided | Fails; picking the sides queues it again |
| `SIDE_CONFLICT` | The teams of the game are not the teams of the series | Fails |
| `PROCESSING_ABANDONED` | Claims kept expiring until the attempt limit | Fails |

## How a retry is timed

- The first delay is 30 seconds. It doubles with each attempt, up to 30 minutes.
- If OpenDota asks for a longer delay, that delay wins.
- After 5 attempts the import fails.

## Waiting for OpenDota to parse

A new game has only basic data until OpenDota parses its replay.

- The worker asks for a parse when the game is unparsed and started in the last 7 days.
- It checks again every minute, up to 10 times.
- Waiting does not use up attempts.
- After the last check, the basic data is stored anyway.

## When a worker stops in the middle

Each claim has a lease of 2 minutes and a `claim_token`. Every later write names the token.

- If the lease ends, another worker claims the import.
- The first worker's late write is refused, because its token is no longer current.
- An import whose claims keep expiring ends as `PROCESSING_ABANDONED`.

## What the user sees

The response of an import carries `errorCode` and a message that is safe to show. It never carries a stack trace
or the raw payload.

All numbers on this page are defaults. See [Import settings](match-import-settings.md).

## Where to look

| What | Where |
| --- | --- |
| Retry and failure decisions | `opendota/service/MatchImportProcessor.java` |
| Claim, fail, retry, wait | `MatchImportRepository` (`claimNext`, `failClaim`, `retryClaimLater`, `waitForParse`) |
| Parse requests | `opendota/service/MatchParseRequester.java` |
| Tests | `MatchImportProcessorTest`, `MatchParseRequesterTest`, `WorkerRecoveryIntegrationTest` |

Related: [observability.md](../reference/observability.md) for the queue metrics and alerts.
