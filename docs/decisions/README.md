# Decisions

Why DotaOps is built the way it is. One page per decision.

Each record has the same four parts: the **context** that forced a choice, the **decision**, the **alternatives**
with the reason against each, and the **consequences**, including the costs.

## Security and identity

| # | Decision |
| --- | --- |
| 1 | [Global roles are few; captain and staff are capabilities](0001-roles-and-capabilities.md) |
| 3 | [The backend owns all writes](0003-backend-owns-all-writes.md) |
| 4 | [Two sign-in paths lead to one profile](0004-two-sign-in-paths-one-profile.md) |
| 15 | [The audit log is written by a database trigger](0015-audit-by-trigger.md) |
| 27 | [Professional players appear under their real handles, without accounts](0027-real-names-no-accounts.md) |

## Data and consistency

| # | Decision |
| --- | --- |
| 5 | [The backend owns the schema: Flyway and plain SQL](0005-flyway-and-plain-sql.md) |
| 13 | [Conflicting changes: a row lock, plus an optional version check](0013-conflicting-changes.md) |
| 14 | [Images upload directly to storage and are checked afterwards](0014-direct-image-uploads.md) |
| 21 | [Teams and memberships are closed, not deleted](0021-closed-not-deleted.md) |

## Tournaments and games

| # | Decision |
| --- | --- |
| 18 | [A registration keeps a snapshot of the roster](0018-roster-snapshot.md) |
| 19 | [A bracket is stored as slots that name their source](0019-bracket-slots.md) |
| 20 | [A game is a record of its own inside a series](0020-series-and-games.md) |
| 22 | [The import does not guess the sides of a game](0022-sides-are-not-guessed.md) |

## Background work

| # | Decision |
| --- | --- |
| 6 | [Imports run only in a background worker](0006-import-worker.md) |
| 7 | [Notifications go through a transactional outbox](0007-notification-outbox.md) |
| 23 | [Discord notifications are direct messages, and email uses an HTTPS API](0023-notification-channels.md) |
| 24 | [PostgreSQL is the only service that keeps state](0024-postgresql-only-stateful-service.md) |

## Analytics

| # | Decision |
| --- | --- |
| 2 | [Analytics read live SQL; nothing is cached](0002-analytics-on-live-sql.md) |
| 8 | [Public statistics cover public tournaments only](0008-public-statistics-scope.md) |
| 9 | [Win probability comes from our own versioned model](0009-win-probability-model.md) |
| 16 | [The dataset is a replayed professional season](0016-replayed-season-as-dataset.md) |
| 17 | [Game data is stored in typed columns, and a missing value is `null`](0017-typed-columns-and-null.md) |
| 25 | [Positions are inferred from the game, with a confidence](0025-inferred-positions.md) |
| 26 | [Benchmarks use two cohorts that are never mixed](0026-two-benchmark-cohorts.md) |
| 28 | [The draft model ships as an experiment](0028-draft-model-as-experiment.md) |

## Delivery and evaluation

| # | Decision |
| --- | --- |
| 10 | [The API contract is generated from the code](0010-generated-api-contract.md) |
| 11 | [The demo is hosted on free plans, with a keep-alive](0011-hosting.md) |
| 12 | [The evaluation is technical; there is no user study](0012-technical-evaluation.md) |
| 29 | [Monitoring starts from objectives and is kept as tested files](0029-monitoring-as-tested-files.md) |
| 30 | [Rules are tested on a real PostgreSQL](0030-rules-tested-on-postgresql.md) |

## About these records

- They were written on 9 December 2026, after the decisions were made. The reasons come from the code, the
  migration comments and the plans that each record names.
- Where no written reason was found for a rejected option, the record gives the consequence that the option
  would have had. The "Evidence" table of each record says what its reasons rest on.
- A record is not edited when the system changes. A new decision gets a new record that says which one it
  replaces.
- Two older documents hold the numbered decisions of the analytics work in full:
  [analytics-data-plan.md](../plans/analytics-data-plan.md) and [public-analytics-plan.md](../plans/public-analytics-plan.md).

## Adding a record

1. Copy an existing record and take the next number.
2. Keep it to one screen. Link to the page that describes the result; do not repeat it.
3. Add it to the table above.
