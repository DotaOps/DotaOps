# Groups and brackets

How the approved teams become a schedule of matches.

## In short

- A **group** contains the teams that play one another in a league or compete for two playoff places in a bracket.
- A **bracket** connects each match to the matches that follow it. Teams advance automatically.
- Seeds decide who meets whom. The same input always gives the same bracket.

## Groups

1. Approve the teams. You can prepare brackets before the tournament starts. Select **Start tournament** before editing matches or entering results. If attendance is required, the organizer confirms each team before generating fixtures.
2. In **Round robin**, open **Schedule & standings**. One group includes all approved teams. Generate the schedule and enter results under **Matches**. Each pair plays once. An odd field gives every team one rest round. The final standings decide the winner.
3. In **Groups + playoff**, open **Groups & bracket**. Create at least two groups of at least two teams each. Automatic distribution alternates direction on each pass through the seeds. Move teams using the menu next to their names. Save incomplete groups as a draft or choose **Generate group brackets**.
4. To change the field before play, choose **Reset group brackets** or **Reset schedule** below the fixtures and confirm. This preserves the assignments and clears individual series settings. A started or cancelled match, recorded game or linked import protects the schedule. Older events with only some pools scheduled can still generate the missing pools without replacing the existing fixtures.
5. The round-robin table uses 3 points for a win, 1 for a draw and 0 for a loss. Ties use match wins, game difference, game wins and then team name. All pairs must have a finished result. Restore cancelled matches from **Matches**.
6. In **Groups + playoff**, review the two qualifiers per group, then generate the playoffs. Each winner and runner-up from the same pool enter opposite halves. A later correction cannot change playoff seeds.

### How the two group places are decided

The winner of the upper final takes first place. Teams that lose earlier in the upper bracket drop into the lower bracket. The lower survivor plays the loser of the upper final for second place. Both qualifiers advance. A bye advances a team without adding a lower opponent. A two-team group uses one match to decide both places.

A four-team group plays five matches.

```mermaid
flowchart LR
  a["Semifinal A"] -->|winner| top["1st place"]
  b["Semifinal B"] -->|winner| top
  a -->|loser| lower["Lower round"]
  b -->|loser| lower
  top -->|loser| second["2nd place"]
  lower -->|winner| second
  top -->|winner| playoffs["Playoffs"]
  second -->|winner| playoffs
```

Events that already have round-robin group fixtures keep their original qualification rules. Clearing unplayed fixtures and regenerating them switches those groups to brackets.

## Brackets

1. The organizer asks for the bracket of a stage (by default `Playoffs`).
2. The backend takes the participants in seed order.
   - `groups_playoff` takes the two qualifiers from each completed group.
   - `single_elimination` uses all active approved teams. Placement is automatic and respects previously saved seeds. Existing `best_of_three_playoff` tournaments use single elimination with their saved series length.
3. The bracket size is the next power of two. Missing opponents become **byes**.
4. A team with a bye moves to the next round at once.

```mermaid
flowchart LR
  m1["Semifinal 1<br/>seed 1 vs seed 4"] -->|"winner"| f["Final"]
  m2["Semifinal 2<br/>seed 2 vs seed 3"] -->|"winner"| f
```

## Slots

Each match has two slots. A slot says where its team comes from.

| `source_type` | The team is |
| --- | --- |
| `seed` | The team with that seed |
| `bye` | Nobody; the opponent advances |
| `winner` | The winner of another match |
| `loser` | The loser of another match |
| `manual` | Put there by the organizer |

## Advancement

When a match finishes, its winner and loser move into the slots that refer to their respective results.

- Every move adds a row to `match_advancement_audit_logs`.
- A locked slot or a manually filled slot is never overwritten.
- If the next match has already started, the move is refused and the organizer must resolve it.

## Rules

- A stage has one bracket. A second request is refused unless it asks to regenerate.
- A bracket cannot be regenerated once a result or a linked game exists.
- Organizers can move teams between groups before generating fixtures. The server determines the seed order.
- The database allows one match per stage, round and bracket position.
- Groups cannot be changed after the playoffs are generated.

## Resetting a bracket or a live tournament

Choose **Reset bracket** or **Reset playoffs** below an unplayed bracket to remove its fixtures and series settings. An automatic bye does not count as a played match. Group results, approvals, attendance and tournament status stay in place. A confirmation for an older bracket cannot remove a newer one.

To start a live tournament over, choose **Reset tournament** at the bottom of its bracket or schedule tab. Confirming permanently removes all groups, brackets, matches, linked games and results for that tournament. The tournament returns to **Published** and the organizer sees the registrations again. Team approvals, attendance, registration seeds, dates and settings stay in place. The original registration and check-in windows still apply.

Generate a new schedule or bracket, then choose **Start tournament**. An old reset confirmation cannot reset this new run.

## Where to look

| What | Where |
| --- | --- |
| Code | `tournament/service/TournamentGroupService.java`, `TournamentBracketService.java`, `MatchAdvancementService.java` |
| Endpoints | `/api/organizer/tournaments/{id}/group-stage`, `/api/organizer/tournaments/{id}/groups`, `/api/organizer/tournament-groups/{id}/...`, `/api/organizer/tournaments/{id}/bracket/generate`, `/api/organizer/tournaments/{id}/bracket/reset`, `/api/public/tournaments/{id}/bracket` |
| Data | `tournament_groups`, `tournament_group_teams`, `match_slots`, `match_advancement_audit_logs` |
| Tests | `TournamentBracketServiceTest`, `TournamentBracketGenerationIntegrationTest`, `BracketConcurrencyIntegrationTest`, `TournamentGroupStandingsIntegrationTest`, `MatchAdvancementServiceTest` |

Previous: [Registration and check-in](registration-and-check-in.md). Next: [Matches and results](matches-and-results.md).

Why it is built this way: [a bracket is stored as slots](../decisions/0019-bracket-slots.md).
