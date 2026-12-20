# Match lifecycle and conflicting changes

This page describes which organizer actions a match allows in each status, and what happens when two people change the same match or registration at once (#150, #151). The code that decides is `MatchAction` and `TournamentRegistrationStatus.canBeReviewedTo`; this page shows the same rules.

## Match actions by status

| Action | Endpoint | scheduled | ready | live | finished | cancelled |
| --- | --- | --- | --- | --- | --- | --- |
| Change format | `PATCH /api/organizer/matches/{id}/format` | yes | yes | yes | – | – |
| Schedule | `PATCH /api/organizer/matches/{id}/schedule` | yes | yes | – | – | – |
| Start | `POST /api/organizer/matches/{id}/start` | yes | yes | – | – | – |
| Cancel | `POST /api/organizer/matches/{id}/cancel` | yes | yes | yes | – | – |
| Restore | `POST /api/organizer/matches/{id}/restore` | – | – | – | – | yes |
| Finish | `POST /api/organizer/matches/{id}/finish` | yes | yes | yes | – | – |
| Submit result | `PATCH /api/organizer/matches/{id}/result` | yes | yes | yes | yes (a correction) | – |

Other conditions:

- The format request accepts `bestOf` of 1, 3 or 5 before the series has a score or linked game. It changes only that match.
- Start needs both teams and a scheduled time that has passed (or none).
- Finish needs a valid result already stored.
- Every match action and attached game change requires a `live` tournament. The organizer can generate brackets and see upcoming matches before selecting **Start tournament**. The match editor no longer asks for dates.
- Both teams must qualify before the organizer can cancel a bracket match.
- A refused action answers 409 `CONFLICT` and changes nothing.

## Registration reviews

The organizer may approve, waitlist or reject a pending team and change an approval or waitlist decision. Rejection closes that application. The captain can submit one more application while registration is open. Reviews are refused once a registration has checked in, or when the tournament no longer accepts registration changes.

## Conflicting changes

Every action on one tournament's matches or registrations first takes that tournament's row lock, so they run one at a time and each sees the current row. That alone does not stop a decision made from an outdated page: the second request would simply overwrite the first. So each request may say which version it saw:

| Request | Field | Compared with |
| --- | --- | --- |
| Match actions | `expectedUpdatedAt` | the match's `updatedAt` |
| Registration reviews | `expectedStatus`, `expectedAttempt` | the registration's `status` and submission number |

When the field is given and no longer matches, the request answers 409 with code `STALE_STATE` and changes nothing. The organizer pages send these fields with every action and reload the record when they get `STALE_STATE`. The fields are optional, so older clients and scripts keep working without the check.

Sending the same decision again is not a conflict. The same result for a finished match, or the same review status, returns the record unchanged, within the same attempt, and sends no second notification.

`MatchActionConcurrencyIntegrationTest` and `RegistrationReviewConcurrencyIntegrationTest` run the conflicting requests at the same moment against Postgres.
