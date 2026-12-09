# 10. The API contract is generated from the code and checked in CI

> **Status:** accepted · **Recorded:** 9 December 2026

## Context

The API has many endpoints. Hand-written lists of them existed in several documents and had drifted apart from
the code.

## Decision

`docs/api/openapi.json` is the only list of endpoints. It is generated from the controllers.

A test, `OpenApiDocumentTest`, generates the document, validates it, checks the documented access rules against
real requests, and fails when the committed file differs from the code.

## Alternatives

| Option | Why not |
| --- | --- |
| Hand-written endpoint tables | They drift from the code, and nothing notices |
| Generate the document but do not commit it | A reader of the repository could not see the API without running the backend |
| Only serve the document from the running backend | That endpoint is off by default, so the hosted backend exposes nothing extra |

## Consequences

- A change of the API that forgets the document fails the build.
- Other pages describe behavior and link to the document. They do not repeat paths and field lists.
- Older routes that were replaced answer with `Deprecation` and `Sunset` headers until 1 February 2027.
- The generated file is large and is read with a tool, not by eye.

## Evidence

| What | Where |
| --- | --- |
| The document and its index | [api/openapi.json](../api/openapi.json), [api/README.md](../api/README.md) |
| Test | `OpenApiDocumentTest` |
| CI | `.github/workflows/backend-ci.yml` |
| Canonical routes | [api/tournament-match-api.md](../api/tournament-match-api.md) |
