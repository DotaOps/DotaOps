# A tournament from start to finish

One activity diagram of the main process: who does what, in which order, from creating a tournament to its last
result.

> **Status:** current · **Verified:** 9 December 2026 against the feature pages it links to, at `5f3f257`

## In short

- Three lanes: the organizer with their referees, the captain, and the backend.
- The diagram shows one common order. Games can also be linked after a result is entered.
- Every box has its own page with the rules; the table below leads to it.

## The flow

```mermaid
flowchart TB
    start(["Start"])

    subgraph org["Organizer or referee"]
        create["Create the tournament"]
        publish["Publish it"]
        review{"Approve the registration?"}
        build["Seed the teams, create groups,<br/>generate the bracket"]
        begin["Start the tournament"]
        run["Schedule and start a match"]
        linkgames["Link the games of the series"]
        pick["Pick the sides"]
        result["Enter the result,<br/>finish the match"]
        finish["Finish the tournament"]
    end

    subgraph cap["Captain"]
        register["Register the team"]
        checkin["Check in"]
    end

    subgraph sys["Backend"]
        snapshot["Store the roster snapshot,<br/>notify the organizer"]
        notify["Notify the captain"]
        importgame["Import each game from OpenDota"]
        sides{"Sides decided?"}
        store["Store the game data"]
        advance["Put the winner into the next match,<br/>write the advancement log"]
        more{"Matches left?"}
    end

    out(["The team waits or is out"])
    stop(["End: results and statistics are public"])

    start --> create --> publish --> register --> snapshot --> review
    review -->|"yes"| notify --> checkin --> build --> begin --> run --> linkgames --> importgame --> sides
    review -->|"no: reject or waitlist"| out
    sides -->|"yes"| store --> result --> advance --> more
    sides -->|"no"| pick --> importgame
    more -->|"yes"| run
    more -->|"no"| finish --> stop
```

## The steps

| Step | Rule in one line | Page |
| --- | --- | --- |
| Create, publish, start, finish | The status goes `draft`, `published`, `live`, `finished`, `archived` | [Tournaments](tournaments.md) |
| Register the team | Only the captain; the roster is copied at that moment | [Registration and check-in](registration-and-check-in.md) |
| Approve, reject, waitlist | A review can change an earlier decision | [Registration and check-in](registration-and-check-in.md) |
| Check in | Optional; when it is on, every approved team checks in before the start | [Registration and check-in](registration-and-check-in.md) |
| Seed, groups, bracket | The same seeds always give the same bracket | [Groups and brackets](groups-and-brackets.md) |
| Schedule and start a match | Starting needs both teams and a scheduled time that has passed | [Matches and results](matches-and-results.md) |
| Link the games | The request only queues the game; a worker imports it | [Match import](match-import.md) |
| Pick the sides | Needed only when the backend cannot decide them; it never guesses | [Sides of a game](match-import-sides.md) |
| Enter the result | The score must fit the series and the imported games | [Matches and results](matches-and-results.md) |
| Put the winner into the next match | A locked slot is not overwritten; every move is logged | [Groups and brackets](groups-and-brackets.md) |
| Notify | The notification is written in the same transaction and sent later | [Notifications](notifications.md) |

## What the diagram leaves out

- Cancelling a match, and changing a result after the fact.
- An import that fails; see [Failures and retries](match-import-failures.md).
- The group stage in detail: its matches run through the same loop.

Related: [use cases](../architecture/use-cases.md), [all diagrams](../architecture/diagrams.md).
