# Use cases

Who uses DotaOps, and for what. Two use case diagrams and a list that leads to the page of each use case.

> **Status:** current · **Verified:** 9 December 2026 against `SecurityConfig` and the feature pages at `5f3f257`

## In short

- Five kinds of people use the system: guest, player, captain, organizer with their staff, and admin.
- A player can do what a guest can. A captain is a player with one more right on their own team.
- Three outside systems take part: OpenDota, Steam, and the two notification services.

## Guests, players and captains

```mermaid
flowchart LR
    guest(("Guest"))
    player(("Player"))
    captain(("Captain"))
    steam(("Steam"))

    subgraph dotaops["DotaOps"]
        browse(["Browse tournaments, brackets and results"])
        stats(["Read public statistics and game pages"])
        draft(["Simulate a draft"])
        signin(["Register and sign in"])
        profile(["Edit the profile, link Steam and Discord"])
        team(["Create or join a team"])
        own(["Read own and team analytics"])
        recent(["Import own recent matches"])
        inbox(["Read notifications"])
        roster(["Manage the roster"])
        register(["Register the team for a tournament"])
    end

    guest --- browse
    guest --- stats
    guest --- draft
    guest --- signin
    player --- profile
    player --- team
    player --- own
    player --- recent
    player --- inbox
    captain --- roster
    captain --- register
    signin --- steam
    player -.->|"can also do what a"| guest
    captain -.->|"is a"| player
```

## Organizers, staff and admins

```mermaid
flowchart LR
    organizer(("Organizer"))
    referee(("Referee"))
    admin(("Admin"))
    opendota(("OpenDota"))
    channels(("Resend and Discord"))

    subgraph dotaops["DotaOps"]
        create(["Create and publish a tournament"])
        staff(["Manage the staff"])
        review(["Review registrations and seed teams"])
        checkin(["Confirm team attendance"])
        bracket(["Create groups and generate the bracket"])
        run(["Schedule, start and finish matches"])
        result(["Enter a result"])
        linkgames(["Link games to a series"])
        importgame(["Import a game"])
        notify(["Send a notification"])
        audit(["Read the audit log"])
        catalog(["Sync the hero catalog"])
    end

    organizer --- create
    organizer --- staff
    organizer --- review
    organizer --- checkin
    organizer --- bracket
    referee --- run
    referee --- result
    referee --- linkgames
    linkgames -.->|"includes"| importgame
    importgame --- opendota
    review -.->|"includes"| notify
    run -.->|"includes"| notify
    notify --- channels
    admin --- audit
    admin --- catalog
    organizer -.->|"can also do what a"| referee
    admin -.->|"can also do what an"| organizer
```

A circle is an actor, a rounded box is a use case, and the frame is the system. Mermaid has no use case diagram of
its own, so these are flowcharts drawn by the same rules.

## Where each use case is described

| Use case | Page |
| --- | --- |
| Browse tournaments, brackets and results | [Tournaments](../features/tournaments.md), [Groups and brackets](../features/groups-and-brackets.md) |
| Read public statistics and game pages | [Public statistics](../features/public-statistics.md), [Game page](../features/game-page.md) |
| Simulate a draft | [Draft simulation](../features/draft-simulation.md) |
| Register, sign in, edit the profile | [Accounts and profiles](../features/accounts-and-profiles.md) |
| Create or join a team, manage the roster | [Teams](../features/teams.md) |
| Read own and team analytics | [Player and team analytics](../features/player-and-team-analytics.md) |
| Import own recent matches, import a game, link games | [Match import](../features/match-import.md) |
| Read and send notifications | [Notifications](../features/notifications.md) |
| Register a team, check in, review registrations | [Registration and check-in](../features/registration-and-check-in.md) |
| Create a tournament, manage the staff | [Tournaments](../features/tournaments.md) |
| Run matches, enter a result | [Matches and results](../features/matches-and-results.md) |
| Read the audit log, sync the hero catalog | [Admin tools](../features/admin-tools.md) |

## Notes

- An admin can manage every tournament and every team, but does not play: creating a team needs the player role.
- An organizer account has no team and no personal analytics.
- The exact right for every action is in [Roles and permissions](../reference/roles-and-permissions.md).

Related: [the whole flow of a tournament](../features/tournament-flow.md), [all diagrams](diagrams.md).
