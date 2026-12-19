# A tournament from start to finish

Two activity diagrams of the main process: who does what, in which order, from creating a tournament to its last
result.

> **Status:** current · **Verified:** 9 December 2026 against the feature pages it links to, at `5f3f257`

## In short

- Three actors: the organizer with their referees, the captain, and the backend.
- The diagrams show one common order. Games can also be linked after a result is entered.
- Every box has its own page with the rules; the table below leads to it.

## Before the first match

```mermaid
flowchart TB
    start(["Start"])
    create["Organizer:<br/>create the tournament"]
    publish["Organizer:<br/>publish it"]
    register["Captain:<br/>register the team"]
    snapshot["Backend:<br/>store the roster snapshot, notify the organizer"]
    review{"Organizer:<br/>approve?"}
    out(["The team waits or is out"])
    notify["Backend:<br/>notify the captain"]
    checkin["Organizer:<br/>confirm attendance if required"]
    build["Organizer:<br/>seed the teams, create groups, generate the bracket"]
    begin["Organizer:<br/>start the tournament"]
    matches(["The matches begin"])

    start --> create --> publish --> register --> snapshot --> review
    review -->|"no: reject or waitlist"| out
    review -->|"yes"| notify --> checkin --> build --> begin --> matches
```

## Every match

```mermaid
flowchart TB
    run["Organizer or referee:<br/>schedule and start the match"]
    linkgames["Organizer or referee:<br/>link the games of the series"]
    importgame["Backend:<br/>import each game from OpenDota"]
    sides{"Sides decided?"}
    pick["Organizer or referee:<br/>pick the sides"]
    store["Backend:<br/>store the game data"]
    result["Organizer or referee:<br/>enter the result, finish the match"]
    advance["Backend:<br/>put the winner into the next match, write the advancement log"]
    more{"Matches left?"}
    finish["Organizer:<br/>finish the tournament"]
    stop(["End: results and statistics are public"])

    run --> linkgames --> importgame --> sides
    sides -->|"no"| pick --> importgame
    sides -->|"yes"| store --> result --> advance --> more
    more -->|"yes"| run
    more -->|"no"| finish --> stop
```

Each box starts with who acts. These are activity diagrams drawn as Mermaid flowcharts.

## The steps

| Step | Rule in one line | Page |
| --- | --- | --- |
| Create, publish, start, finish | The status goes `draft`, `published`, `live`, `finished`, `archived` | [Tournaments](tournaments.md) |
| Register the team | Only the captain; the roster is copied at that moment | [Registration and check-in](registration-and-check-in.md) |
| Approve, reject, waitlist | The organizer can approve a waitlisted team. A rejected team must apply again and has two attempts in total. | [Registration and check-in](registration-and-check-in.md) |
| Check in | If enabled, the organizer confirms each approved team's attendance before starting. | [Registration and check-in](registration-and-check-in.md) |
| Seed, groups, bracket | The same seeds always give the same bracket | [Groups and brackets](groups-and-brackets.md) |
| Schedule and start a match | Starting needs both teams and a scheduled time that has passed | [Matches and results](matches-and-results.md) |
| Link the games | The request only queues the game; a worker imports it | [Match import](match-import.md) |
| Pick the sides | Needed only when the backend cannot decide them; it never guesses | [Sides of a game](match-import-sides.md) |
| Enter the result | The score must fit the series and the imported games | [Matches and results](matches-and-results.md) |
| Put the winner into the next match | A locked slot is not overwritten; every move is logged | [Groups and brackets](groups-and-brackets.md) |
| Notify | The notification is written in the same transaction and sent later | [Notifications](notifications.md) |

## What the diagrams leave out

- Cancelling a match, and changing a result after the fact.
- An import that fails; see [Failures and retries](match-import-failures.md).
- The group stage in detail: its matches run through the same loop.

Related: [use cases](../architecture/use-cases.md), [all diagrams](../architecture/diagrams.md).
