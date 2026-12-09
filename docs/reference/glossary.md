# Glossary

> **Status:** current · **Verified:** 9 December 2026 against the migrations and `frontend/src/lib/stat-glossary.ts`
> at `f24a113`

The words that DotaOps, its code and these pages use. Look a word up here when a page does not explain it.

## In short

- A **match** is a series; a **game** is one Dota 2 game inside it. The two are never interchangeable.
- A **role** is global (player, organizer, admin). **Captain** and **staff** are rights on one team or tournament.
- **Missing is never zero**: a statistic that could not be measured is empty, not 0.

## Tournaments and teams

| Term | Slovenian | Meaning | In the database |
| --- | --- | --- | --- |
| Tournament | turnir | A competition with teams, stages and matches | `tournaments` |
| Format | format | Which stages a tournament has: a bracket, one group, or groups and a bracket | `tournaments.format` |
| Organizer | organizator | The role that creates and runs tournaments | `profiles.role` |
| Staff | osebje turnirja | People an organizer adds to one tournament | `tournament_staff` |
| Team | ekipa | A group of players with one captain | `teams` |
| Roster | postava | The members of a team. A registration keeps its own copy | `team_members`, `tournament_registration_members` |
| Captain | kapetan | The member who manages the team. A right on one team, not a role | `teams.captain_profile_id` |
| Manual player | ročno dodan igralec | A roster entry for a person without an account | `team_manual_players` |
| Registration | prijava ekipe | A team's entry to one tournament: pending, approved, rejected or waitlisted | `tournament_registrations` |
| Check-in | potrditev udeležbe | A team confirms shortly before the start that it will play | `tournament_registrations.checked_in_at` |
| Seed | nosilec | A team's starting rank; it decides the first pairings | `seed_number` |
| Group stage | skupinski del | Every team of a group plays every other one | `tournament_groups` |
| Standings | lestvica | The order of a group by results | computed |
| Bracket | izločilni del | Knock-out matches; the loser is out | `matches`, `match_slots` |
| Bye | prosti prehod | A slot without an opponent; the team advances without playing | `match_slots.source_type` |
| Advancement | napredovanje | Moving a winner or loser into a later match | `match_advancement_audit_logs` |

## Matches and games

| Term | Slovenian | Meaning | In the database |
| --- | --- | --- | --- |
| Match, series | tekma, serija | Two teams play an odd number of games; the first to win more than half wins | `matches` |
| Game | igra | One Dota 2 game with a Dota match id | `match_games` |
| Slot | mesto v tekmi | One of the two places in a match and where its team comes from | `match_slots` |
| Radiant, Dire | Radiant, Dire | The two sides of a Dota 2 game | `match_players.is_radiant` |
| Draft | izbor junakov | The picks and bans before a game | `match_game_draft` |
| Hero | junak | The character a player controls in one game | `heroes` |
| Position | pozicija | The role played: 1 carry, 2 mid, 3 offlane, 4 soft support, 5 hard support | `match_players.position` |
| Lane | linija | One of the three paths of the map, and the early phase played on it | `match_players.lane_role` |
| Roshan | Roshan | A neutral boss; killing it gives the Aegis | `match_game_objectives` |
| Objective | cilj | A tower, barracks, Roshan or similar gain | `match_game_objectives` |
| Teamfight | skupinski boj | A fight that OpenDota detected, with its gold and experience swing | `match_game_teamfights` |
| Patch | različica igre | The version of Dota 2 a game was played on | `match_games.patch_id` |

## Statistics

| Term | Meaning |
| --- | --- |
| KDA | (Kills + assists) ÷ deaths |
| GPM, XPM | Gold and experience per minute: the total earned divided by the game's length |
| Last hit | Killing a creep, which gives gold |
| Deny | Killing an own creep, so that the enemy gets no gold for it |
| Hero damage, tower damage | Damage dealt to enemy heroes, and to buildings |
| Gold advantage | Radiant's earned gold minus Dire's, minute by minute. Earned gold, not net worth |
| Win probability | Radiant's chance to win at a minute, from DotaOps's own [model](../features/win-probability-model.md) |
| Parsed game | A game whose replay OpenDota analyzed. Only parsed games have advanced data |
| Benchmark | A player's number compared with a group of similar games |
| Cohort | That group: the games a number is compared with |
| Insight | A short finding about a player or team, shown with its confidence |
| Recent form | A player's latest games compared with the ones before |

Every advanced statistic is defined in [analytics-metric-dictionary.md](../analytics-metric-dictionary.md).

## Technical terms

| Term | Slovenian | Meaning |
| --- | --- | --- |
| Profile | profil | The application's user. One profile can have a Supabase login and a Steam login |
| Capability | zmožnost | A right that depends on one object, such as captain of this team |
| Import | uvoz | Fetching one game from OpenDota and storing it |
| Worker | delavec v ozadju | A background loop in the backend that processes queued rows |
| Claim, lease | prevzem, zakup | A worker takes a row for a limited time; a row whose time ran out can be taken again |
| Outbox | odhodni predal | Notifications are stored with the change that caused them and sent later |
| Audit log | revizijska sled | A record of every change to the important tables, written by a database trigger |
| Migration | migracija | One numbered SQL file that changes the schema; applied by Flyway, never edited afterward |
| Row Level Security (RLS) | varnost na ravni vrstic | Database rules that decide which rows a role may read |
| Normalizer | normalizator | The code that turns OpenDota's answer into DotaOps rows. It has a version |
| Replay cache | predpomnilnik posnetkov | Saved OpenDota answers of the 2026 season, used to load it again |
| Season loader | nalagalnik sezone | The backend mode that loads the season from the replay cache |
| Query budget | proračun poizvedb | The highest number of SQL statements an endpoint may run |

## Notes

- The Slovenian words are proposals for the thesis text. Check them against the faculty's usage before using them.
- The page addresses use Slovenian words: `/turnirji`, `/ekipe`, `/organizator`, `/analitika`, `/obvestila`.
- The interface explains its own column names in a tooltip; the texts are in `frontend/src/lib/stat-glossary.ts`.
