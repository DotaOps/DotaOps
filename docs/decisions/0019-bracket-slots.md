# 19. A bracket is stored as slots that name their source

> **Status:** accepted · **In force since:** migrations V2 (slots), V17 (generation) and V19 (locks and the log) · **Recorded:** 9 December 2026

## Context

When a bracket is generated, most of its matches do not know their teams yet. A final knows only that it gets the
winners of two semifinals. An organizer must also be able to put a team into a match by hand.

## Decision

Every match has two rows in `match_slots`. A slot says where its team comes from: a `seed`, a `bye`, the
`winner` or `loser` of another match, or `manual`.

- When a match finishes, the backend writes its winner into the slot that points to it.
- Every such move adds a row to `match_advancement_audit_logs`.
- A locked slot and a slot that the organizer filled by hand are never overwritten.
- If the next match has already started, the move is refused.

## Alternatives

| Option | Why not |
| --- | --- |
| Only two team columns on the match; find the next match from the round and position | It fits one bracket shape only, and a team set by hand cannot be told from one that advanced |
| The whole bracket as one JSON document | No foreign keys, and two organizers who save at once overwrite each other |
| Always overwrite the next match when a result is corrected | A match that is already being played would change its teams silently |

## Consequences

- A correction of a finished result can be refused, and the organizer must resolve it by hand.
- The team is stored twice, in the slot and on the match. Advancement writes both in one transaction.
- The source `loser` exists, but only a single-elimination bracket is generated today.

## Evidence

| What | Where |
| --- | --- |
| Description | [Groups and brackets](../features/groups-and-brackets.md) |
| Code | `tournament/service/TournamentBracketService.java`, `tournament/service/MatchAdvancementService.java` |
| Data | `match_slots`, `match_advancement_audit_logs`; V48 allows one match per bracket position |
| Tests | `TournamentBracketGenerationIntegrationTest`, `MatchAdvancementServiceTest`, `BracketConcurrencyIntegrationTest` |
| Related | [Conflicting changes](0013-conflicting-changes.md) |
