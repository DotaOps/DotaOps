# Backend Analytics API

> Ta dokument je inventar trenutne backend implementacije in DTO-jev, ne normativni semantic source of truth. Canonical analytics source, scope, lifecycle in data-quality pogodba je v [analytics-source-and-scope.md](analytics-source-and-scope.md); ob konfliktu velja canonical pogodba.

Ta dokument opisuje backend pogodbo za FE-15 analytics. Vsi endpointi vracajo samo
realne podatke iz baze. Ce podatkov ni, backend vrne `null`, `0` ali prazne sezname.

## Inventar endpointov

Stanje 4. 12. 2026 (benchmarki dodani 6. 12. 2026), preverjeno proti kontrolerjem v `backend/.../analytics/web`, `MeMatchImportController` in
`SecurityConfig`. Vsi so `GET`, razen kjer je navedeno drugace.

| Endpoint | Dostop | Kontroler | Opis |
| --- | --- | --- | --- |
| `/api/me/analytics` | `PLAYER` | `MeAnalyticsController` | Metrike in hero agregati trenutnega igralca |
| `/api/me/analytics/progress` | `PLAYER` | `MeAnalyticsController` | Surove match-level vrednosti |
| `/api/me/analytics/heroes` | `PLAYER` | `MeAnalyticsController` | Hero pool trenutnega igralca (`limit` privzeto 25); V1, frontend ga ne uporablja vec |
| `/api/me/analytics/heroes/{heroId}/mastery` | `PLAYER` | `MeAnalyticsController` | Hero mastery porocilo; V1, frontend ga ne uporablja vec |
| `/api/me/analytics/heroes/v2` | `PLAYER` | `MePersonalAnalyticsController` | Hero Analytics V2: tabela herojev, izbran heroj, forma, primerjava s povprecjem in mastery ([hero-analytics-v2.md](hero-analytics-v2.md)) |
| `/api/me/analytics/insights` | `PLAYER` | `MeAnalyticsController` | Deterministicni insighti; V1, frontend ga ne uporablja vec |
| `/api/me/analytics/insights/v2` | `PLAYER` | `InsightController` | Insight feed z zaupanjem: osebne igre, tudi samostojne ([insights.md](insights.md)) |
| `/api/me/analytics/snapshot` | `PLAYER` | `MePersonalAnalyticsController` | Osebni posnetek (#163) |
| `/api/me/analytics/form` | `PLAYER` | `MePersonalAnalyticsController` | Zadnja forma 5/10/20 (#164) |
| `/api/me/analytics/benchmarks` | `PLAYER` | `MePersonalAnalyticsController` | Osebni benchmarki, OpenDota percentili (#165) |
| `/api/me/team/analytics` | `PLAYER` | `MeAnalyticsController` | Analitika trenutne ekipe |
| `POST /api/me/match-imports/recent` | `PLAYER` | `MeMatchImportController` | "Import my recent matches" (vrne `202`) |
| `POST /api/me/match-imports/history` | `PLAYER` | `MeMatchImportController` | "Import full history" (vrne `200`) |
| `/api/me/match-imports` | `PLAYER` | `MeMatchImportController` | Seznam igralcevih lastnih importov |
| `/api/teams/{teamId}/analytics` | `PLAYER`, `ADMIN` | `TeamAnalyticsController` | Team Analytics V1 (#169) |
| `/api/teams/{teamId}/benchmarks` | `PLAYER`, `ADMIN` | `TeamAnalyticsController` | Benchmarki po poziciji (#165) |
| `/api/teams/{teamId}/insights` | `PLAYER`, `ADMIN` | `InsightController` | Insight feed ekipe, pravila dostopa kot Team Analytics V1 ([insights.md](insights.md)) |
| `/api/organizer/analytics` | `ADMIN` | `OrganizerAnalyticsController` | Pregled turnirjev |
| `/api/organizer/tournaments/{tournamentId}/analytics` | `ADMIN` | `OrganizerAnalyticsController` | Analitika enega turnirja |
| `/api/analytics/compare/teams` | `PLAYER`, `ADMIN` | `AnalyticsComparisonController` | Compare V2, ekipa proti ekipi (#167) |
| `/api/analytics/compare/players` | `PLAYER`, `ADMIN` | `AnalyticsComparisonController` | Compare V2, igralec proti igralcu (#167) |
| `/api/analytics/compare/players/candidates` | `PLAYER`, `ADMIN` | `AnalyticsComparisonController` | Iskanje kandidatov za primerjavo |
| `/api/public/analytics/players` | javno | `PublicAnalyticsController` | Javne metrike igralcev |
| `/api/public/analytics/teams` | javno | `PublicAnalyticsController` | Javne metrike ekip |
| `/api/public/analytics/heroes` | javno | `PublicAnalyticsController` | Javne hero metrike |
| `/api/public/analytics/tournaments` | javno | `PublicAnalyticsController` | Javne metrike turnirjev |
| `/api/public/analytics/tournaments/{tournamentId}` | javno | `PublicAnalyticsController` | Javne metrike enega turnirja |
| `/api/public/stats/heroes` | javno | `PublicStatsController` | Javna tabela herojev, stran `/stats` ([public-analytics-api.md](public-analytics-api.md)) |
| `/api/public/stats/players` | javno | `PublicStatsController` | Javna tabela igralcev |
| `/api/public/stats/teams` | javno | `PublicStatsController` | Javna tabela ekip |
| `/api/public/stats/filters` | javno | `PublicStatsController` | Vrednosti filtrov strani `/stats` |
| `/api/public/stats/heroes/{slug}` | javno | `PublicStatsController` | Javna stran heroja `/stats/heroes/{slug}`; heroj brez javne sledi vrne `404` |
| `/api/public/stats/players/{profileId}` | javno | `PublicStatsController` | Javna stran igralca `/stats/players/{profileId}`; profil brez javne igre vrne `404` |
| `/api/public/stats/teams/{slug}` | javno | `PublicStatsController` | Javna stran ekipe `/stats/teams/{slug}`; ekipa brez javne igre vrne `404` |
| `/api/public/games` | javno | `PublicGamesController` | Javni seznam iger, zavihek Matches na `/stats` in povezave s strani turnirja |
| `/api/public/games/{dotaMatchId}` | javno | `PublicGamesController` | Javna stran igre `/stats/matches/{dotaMatchId}`; nejavna igra vrne `404` |
| `/api/public/tournaments/{tournamentId}/insights` | javno | `InsightController` | Insight feed javnega turnirja s filtri zavihka Analytics; nejavni turnir vrne `404` ([insights.md](insights.md)) |
| `/api/public/matches/{matchId}/insights` | javno | `InsightController` | Insight feed javne serije; nejavna serija vrne `404` ([insights.md](insights.md)) |
| `/api/organizer/lookups/tournaments` | `ORGANIZER`, `ADMIN` | `AnalyticsLookupController` | Upravljani turnirji |
| `/api/me/lookups/teams` | `PLAYER` (service) | `AnalyticsLookupController` | Igralceve aktivne ekipe |
| `/api/teams/{teamId}/lookups/players` | prijavljen | `AnalyticsLookupController` | Igralci ekipe |
| `/api/lookups/heroes` | javno | `AnalyticsLookupController` | Referencni heroji |
| `POST /api/admin/analytics/refresh` | `ADMIN` | `AdminAnalyticsController` | Rocni refresh `mv_*` pogledov |

"Prijavljen" pomeni katerokoli veljavno sejo; podrobna pravila scope-a doloci service (opisano spodaj). Endpointi za
organizerjev import iger (`/api/organizer/matches/{matchId}/games`) in splosni `/api/match-imports` niso analytics
endpointi in tu niso opisani.

## Filtri

Skupni filtri, kjer so smiselni:

- `tournamentId` ali `tournament_id`
- `teamId` ali `team_id`
- `profileId` ali `profile_id`
- `heroId` ali `hero_id`
- `from`
- `to`
- `limit`

`limit` ima privzeto vrednost `10` in maksimalno vrednost `100`.

`from` in `to` sta ISO datetime vrednosti. Casovni filter uporablja:

```sql
coalesce(
  match_games.started_at,
  match_games.finished_at,
  matches.started_at,
  matches.finished_at,
  matches.scheduled_at,
  match_games.created_at,
  matches.created_at
)
```

Semantika je `from <= timestamp < to`. `from >= to` (tudi enaki meji) vrne `400 BAD_REQUEST`.
Ce sta poslana camelCase in snake_case parameter (npr. `tournamentId` in `tournament_id`) z razlicnima
vrednostma, backend vrne `400 BAD_REQUEST`, namesto da bi tiho izbral eno vrednost. Validacijo izvaja
skupni `AnalyticsScopeRequest` (pogodba `AnalyticsScope`, poglavje 13 v
[analytics-source-and-scope.md](analytics-source-and-scope.md)).
Pri import summary podatkih se za import filtre uporablja
`coalesce(match_imports.completed_at, match_imports.started_at, match_imports.requested_at, match_imports.created_at)`.

### Pogodba filtrov (22. Uskladi analytics filtre, URL in authorization)

Vsi analytics kontrolerji (`Me*`, `TeamAnalytics`, `AnalyticsComparison`, `OrganizerAnalytics`, `PublicAnalytics`)
berejo filtre z istim `AnalyticsScopeRequest.alias`, zato ista napaka povsod dobi isti odgovor.

| Parameter | Tip | Privzeto | Opomba |
| --- | --- | --- | --- |
| `tournamentId` / `tournament_id` | UUID | vsi turnirji | Na `/organizer/tournaments/{id}/analytics` mora biti enak poti. |
| `teamId` / `team_id` | UUID | vse ekipe | Na `/teams/{teamId}/analytics` je ekipa pot; Team Compare ga ne bere. |
| `profileId` / `profile_id` | UUID | prijavljeni igralec (osebni endpointi) | Tuj profil na `/me/**` je `403 FORBIDDEN`. |
| `heroId` / `hero_id` | UUID | vsi heroji | Podatkovni filter (`heroFilterId`). Frontend ga ne poslje (glej spodaj). |
| `from`, `to` | ISO-8601 instant | brez meje | `from <= cas < to`; `from >= to` je `400 BAD_REQUEST`. |
| `limit` | int | `10` | Najvec `100`. |

Kombinacije: vsi filtri se med seboj sestevajo (AND). Neznani parametri se ignorirajo. Isti parameter v obeh
zapisih z razlicnima vrednostma je `400 BAD_REQUEST`.

Odgovori na napake, nikoli z delnimi podatki (`data` manjka):

| Primer | Status | `code` | `errors[0].field` |
| --- | --- | --- | --- |
| Neveljaven UUID ali cas (`teamId=abc`, `from=yesterday`) | 400 | `VALIDATION_FAILED` | ime parametra |
| Manjkajoc obvezen parameter (npr. `teamAId`) | 400 | `VALIDATION_FAILED` | ime parametra |
| `from >= to`, neskladna camelCase/snake_case vrednost | 400 | `BAD_REQUEST` | — |
| Tuj profil, ekipa ali turnir brez pravic | 403 | `FORBIDDEN` | — |
| Neobstojeca ali skrita ekipa/turnir/profil | 404 | `RESOURCE_NOT_FOUND` | — |

`GlobalExceptionHandler` pretvori `MethodArgumentTypeMismatchException` in
`MissingServletRequestParameterException` v `VALIDATION_FAILED` za vse endpointe, ne le za analitiko.

**URL v frontendu.** `frontend/src/lib/analytics-url-state.ts` je edini modul, ki bere in pise URL strani
`/analitika`: `tab`, `range` (`all`, `30d`, `90d`, `custom`), `from`, `to`, `teamId`, `tournamentId` in
`selectedHeroId`.

- `selectedHeroId` je samo izbira heroja za podrobnosti na zavihku Heroes. Ni podatkovni filter: backend ga dobi le
  kot `selectedHeroId` na `/api/me/analytics/heroes/v2` (za podrobnosti), nikoli kot `heroId` ali `heroFilterId`;
  stari parameter `heroId` v URL-ju se prebere kot `selectedHeroId`.
- Neveljavne vrednosti (napacen UUID, neznan `range`) se ob branju zavrzejo, zato jih frontend nikoli ne poslje.
- Ko se seznami nalozijo, stran preveri odvisne izbire: ekipa ali turnir, ki ju ni v filtru, se odstrani. Ce se seznam
  ne nalozi, izbira ostane. Izbran heroj ostane izbran tudi brez iger pod filtri; podrobnosti pokazejo prazno stanje
  brez verdikta (Hero Analytics V2, 8. 12. 2026).
- Testi: `analytics-url-state.test.ts` (round trip), Cypress `player-personal-analytics.cy.ts` (reload ohrani
  filtre, zavihek in heroja) in backend `AnalyticsFilterContractTest` (400/403 na 15 analytics endpointih).

## Role-based analytics

### Current player

`GET /api/me/analytics`

Dostop: samo `ROLE_PLAYER`.

Query parametri: skupni filtri. `profileId` je lahko prazen ali enak trenutnemu profilu.
Drug `profileId` vrne `403 FORBIDDEN`.

Response:

- `metrics`: agregati za trenutnega igralca
- `heroPerformance`: hero agregati za trenutnega igralca
- `matchHistory`: trenutno stabilen empty-state seznam

`GET /api/me/analytics/progress` vraca surove match-level vrednosti za trenutnega
igralca. Te vrednosti se ne utezujejo in ostanejo enake podatkom iz normaliziranega
`match_players` vira.

`GET /api/me/analytics/insights` (V1) vraca determinicne interpretacije za trenutnega
igralca. Nadomesca ga insight feed z zaupanjem (`/api/me/analytics/insights/v2`, [insights.md](insights.md)). Trend insighti lahko uporabijo context-aware utezi za zelo slabe ali stomp
igre, vendar samo pri interpretaciji dolgorocnih povprecij. Surovi progress in match
history podatki se ne spremenijo.

`GET /api/me/analytics/snapshot` (#163) in `GET /api/me/analytics/form` (#164) vracata
osebni posnetek (pokritost, povzetek, heroji, zadnje igre) in zadnjo formo (okna 5/10/20,
Radiant/Dire in aplikacija/samostojne igre). Za razliko od ostalih analitik stejeta tudi
samostojne igre (`match_games.match_id` je prazen), ker igralec bere samo svoje vrstice.
Dostop: samo `ROLE_PLAYER`; skupni filtri razen `limit`; drug `profileId` vrne `403`.
Polna pogodba, stanja (`EMPTY`, `INSUFFICIENT_DATA`, `PARTIAL`, `OK`) in pravila stetja so v
[personal-analytics-snapshot-api.md](personal-analytics-snapshot-api.md).

`GET /api/me/analytics/heroes` vraca hero pool trenutnega igralca (seznam `PlayerHeroPerformanceResponse`).
Dostop: samo `ROLE_PLAYER`; skupni filtri, `limit` privzeto `25`, najvec `100`. Poizvedba je vezana na
turnirske igre (`matches` in `tournaments` sta inner join), zato standalone igre iz "Import my recent
matches" tu se niso vidne (glej Znane omejitve).

### Lastni importi (`/api/me/match-imports`)

`POST /api/me/match-imports/history` pridobi osebne statistike vseh javno dostopnih iger
povezanega računa, vključno z nestandardnimi načini igre. Odgovor `200` vsebuje `imported`
(število različnih uporabnih iger v odgovoru ponudnika, vključno z že znanimi) in `skipped`
(neveljaven ID, manjkajoč rezultat, stran ali KDA). Obe števili sta pri prazni zgodovini nič.
Dostop, omejitev pogostosti zahtev in napake so enaki kot pri `/recent`.
Uvoz shrani osebne podatke v `personal_match_history` in ne ustvarja opravil v čakalni vrsti.
Pri prekrivanju ima podrobni zapis igralca prednost, zato se igra šteje samo enkrat.

`POST /api/me/match-imports/recent` ("Import my recent matches", plan 3.2) prebere zadnjih 50 javnih iger
igralcevega povezanega Steam racuna z OpenDota in jih postavi v vrsto kot standalone importe za worker. Nove igre
se dodajo, neuspesni importi se ponovno postavijo v vrsto, ze znane igre se preskocijo.

- Dostop: samo `ROLE_PLAYER`. Odgovor je `202 ACCEPTED` z `found`, `queued`, `requeued`, `alreadyImported`.
  `found = 0` pomeni, da OpenDota ne vrne javnih iger (zasebni podatki v Dota klientu ali brez iger).
- `409 CONFLICT`: profil ne obstaja, Steam racun ni povezan ali iz njega ni mogoce dobiti Dota account id-ja.
- `429`: rate limit (`RequestRateLimiter`): 3 klici na uporabnika v 10 minutah in 30 import zahtev na IP v minuti,
  ker en klic stane do 50 OpenDota zahtev.
- `503 PROVIDER_UNAVAILABLE`: OpenDota seznama iger ne vrne.

`GET /api/me/match-imports` vrne najvec 100 igralcevih lastnih importov: `id`, `dotaMatchId`, `status`,
`errorCode`, `gameStartedAt`, `detail`, `parseOutcome`, `createdAt`, `completedAt`. `detail` je `full` (igra je
parsana, napredne metrike so prisotne), `basic` (shranjena brez parsa), `waiting_for_parse` (worker caka na
OpenDota parse) ali `null`, dokler igra ni shranjena. `parseOutcome` je `parsed`, `timeout` ali `request_failed`
iz `match_imports.metadata.parse`, sicer `null`.

`GET /api/me/analytics/heroes/{heroId}/mastery` vraca podrobno hero mastery porocilo
za trenutnega prijavljenega igralca in izbranega heroja.

Dostop: samo `ROLE_PLAYER`.

Path `heroId` je avtoritativen. Ce query `heroId` ali `hero_id` nasprotuje path
vrednosti, backend vrne `400 BAD_REQUEST`. Ostali skupni filtri (`tournamentId`,
`teamId`, `from`, `to`, `limit`) ostanejo podprti. `profileId` je lahko prazen ali
enak trenutnemu profilu.

Response overview:

- `profileId`, `heroId`, `heroName`
- raw hero metrike: `games`, `wins`, `losses`, `winRate`, `avgKills`, `avgDeaths`,
  `avgAssists`, `kda`, `avgGoldPerMin`, `avgXpPerMin`, `avgLastHits`, `avgDenies`,
  `avgNetWorth`, `avgHeroDamage`, `avgTowerDamage`, `avgHeroHealing`, `avgLevel`
- `recentMatches`: zadnje hero tekme z raw match-level vrednostmi in dodatnim
  context opisom
- `recentTrend`: deterministicna primerjava zadnjega hero okna proti prejsnjemu
  hero oknu
- `comparisonToPlayerOverallBaseline`: strukturirana primerjava hero metrik proti
  igralcevemu overall baseline-u
- `contextSummary`: povzetek context-weighting interpretacije
- `masteryVerdict`: `STRONG`, `STABLE`, `NEEDS_WORK` ali `INSUFFICIENT_DATA`
- `deterministicNotes`: kratke rule-based opombe brez AI/LLM generiranja

Raw metrike v hero mastery response-u ostanejo neposredno iz normaliziranih
`match_players`/`match_games`/`matches` podatkov. Context-aware weighting se uporablja
samo za interpretacijo verdicta, context summary in opombe. Ne zamenja raw kill/death,
economy, damage ali objective vrednosti.

`comparisonToPlayerOverallBaseline` vsebuje po metrikah:

- `metric`
- `heroValue`
- `overallValue`
- `delta`
- `direction`: `BETTER`, `WORSE` ali `SIMILAR`
- `interpretation`

Trenutne primerjane metrike so `winRate`, `KDA`, `GPM`, `XPM`, `deaths`,
`heroDamage`, `towerDamage`, `healing`, `lastHits` in `denies`.

`masteryVerdict` je determinicen:

- `INSUFFICIENT_DATA`: manj kot minimalni sample (`3` hero tekme) ali ni overall
  baseline-a.
- `STRONG`: dovolj tekem, win rate in KDA nista pod baseline-om, vec pomembnih
  metrik je nad baseline-om, malo metrik pa je pod baseline-om.
- `NEEDS_WORK`: vec pomembnih metrik je pod baseline-om ali so smrti slabse skupaj
  s slabso KDA/damage/objective metriko.
- `STABLE`: dovolj tekem in rezultat je vecinoma blizu igralcevega overall baseline-a.

`contextSummary` vrne `averageContextWeight`, `roughGameCount`, `stompLossCount`,
`lowConfidenceCount`, `normalGameCount` in razlagalni `note`. Context weight ima enak
pomen kot pri `/api/me/analytics/insights`: nizja utez pomeni, da se rough/stomp igra
manj uposteva pri interpretaciji, surovi podatki pa ostanejo vidni in nespremenjeni.

Context weight ima razpon `0.35` do `1.00`:

- `1.00`: normalna igra ali premalo konteksta za varno korekcijo.
- `0.35`: minimalna utez za ekstremno slab/stomp kontekst.
- `classification`: `NORMAL`, `ROUGH_GAME`, `STOMP_LOSS` ali `LOW_CONFIDENCE`.
- `reasons`: determinicni razlogi, npr. `HIGH_DEATHS`, `LOW_KDA`,
  `LOW_OBJECTIVE_PRESSURE`, `TEAM_SCORE_DISADVANTAGE`, `SUPPORT_IMPACT_PROTECTED`,
  `INSUFFICIENT_BASELINE`.

Trenutna formula deluje on-the-fly iz obstojecih polj:

- high deaths: lazja/srednja/mocna kazen pri 7/10/14+ deaths,
- low KDA: kazen pod `1.50`, mocnejsa pod `1.00` in `0.60`,
- low objective pressure: nizka tower damage vrednost skupaj z nizkim damage ali
  assists kontekstom,
- team score disadvantage: uporabi team side in radiant/dire score, kadar sta na voljo,
- support protection: visoki assists ali healing zmanjsajo kazen, da support impact ni
  prevec kaznovan.

`PlayerInsightResponse` ima additivno polje `contextWeight`, kadar je insight nastal
iz utezenega rough-game konteksta ali ko endpoint vrne locen `contextWeight` insight.
Stari response fieldi ostanejo nespremenjeni.

### Current player team

`GET /api/me/team/analytics`

Dostop: samo `ROLE_PLAYER`.

`teamId` je lahko prazen ali enak trenutni aktivni ekipi. `profileId`, ce je poslan,
mora biti trenutni aktivni clan te ekipe. Drugace backend vrne `403 FORBIDDEN`.

Response:

- `team`
- `teamSummary`
- `rosterPerformance`
- `recentTeamMatches`

Frontend ta endpoint uporablja samo za to, katera je trenutna ekipa; stevilke na zavihku Team pridejo iz
Team Analytics V1 (spodaj).

### Team Analytics V1

`GET /api/teams/{teamId}/analytics` (#169) vraca povzetek ekipe, formo, serije, hero pool, prispevke
igralcev in delitev po turnirjih. Steje samo application-linked igre (nikoli standalone), igralca pa
za ekipo, za katero je igral v tisti igri, zato sprememba rosterja ne prepise zgodovine.

Dostop: `ROLE_PLAYER` samo za aktivnega clana ali kapetana te ekipe; `ROLE_ADMIN` samo z obveznim
`tournamentId` (brez njega `400`). `ROLE_ORGANIZER` dobi `403` (od 6. 12. 2026 organizer nima analitike).
Filtri: `from`, `to`, `tournamentId`, `heroId`. Polna pogodba je v
[team-analytics-api.md](team-analytics-api.md).

### Organizer overview

`GET /api/organizer/analytics`

Dostop: samo `ROLE_ADMIN` (od 6. 12. 2026; organizer dobi `403`, pot ohrani predpono `/api/organizer`, ki jo klice
admin analytics stran).

Vrne realne count agregate za vse turnirje. `tournamentId`, `teamId`,
`from` in `to` se uporabijo tam, kjer imajo realen vir. `profileId` in `heroId` se
uporabita pri match/import agregatih, kjer obstajajo `match_players` podatki.

### Organizer tournament analytics

`GET /api/organizer/tournaments/{tournamentId}/analytics`

Dostop: samo `ROLE_ADMIN` (od 6. 12. 2026; organizer dobi `403`).

Path `tournamentId` je avtoritativen. Ce query `tournamentId` ali `tournament_id`
nasprotuje path vrednosti, backend vrne `400 BAD_REQUEST`.

Response vsebuje:

- `gamesProcessed`
- `matchesWithoutImport`
- `importCoveragePercent`
- `avgDurationSeconds`
- `tournamentSummary`
- `topTeams`
- `heroMetrics`
- `teamComparison`
- `recentImports`

## Javna analitika

`GET /api/public/analytics/players`, `/teams`, `/heroes`, `/tournaments` in `/tournaments/{tournamentId}`

Dostop: javno (brez prijave). Seznami sprejmejo skupne filtre (`limit` privzeto `10`, najvec `100`) in stejejo
samo odlocene, ne preklicane igre javnih turnirjev: `is_public = true` in status `registration`, `published`,
`live` ali `finished` (skupni predikat `PublicTournamentVisibility`, od 6. 12. 2026, #171). Draft, archived in
zasebni turnirji ter standalone igre niso nikoli vkljuceni. `/tournaments/{tournamentId}` vrne en turnir ali
`404 NOT_FOUND`, tudi za turnir, ki ni javen. Tournament metrike in `mostPickedHeroes` stejejo samo odlocene igre.
Replay sezone (vsi turnirji so javni in `finished`) je zato v celoti viden tudi tu; `recompute.py` v
`tools/replay/` primerja prav te endpointe s surovim cache-om.

`GET /api/public/stats/heroes`, `/players`, `/teams` in `/filters` (6. 12. 2026, faza 2 javne analitike) imajo
svojo pogodbo v [public-analytics-api.md](public-analytics-api.md): isti nabor iger, filtri po turnirju, casu,
patchu, ekipi in poziciji, razvrscanje in strani na strezniku ter `Cache-Control: public, max-age=60`. Stari
endpointi zgoraj ostanejo nespremenjeni.

`GET /api/public/games` in `/api/public/games/{dotaMatchId}` (faza 3) uporabljata isti nabor: igra je javna natanko
tedaj, ko jo tabele stejejo (`PublicStatsRepository.PUBLIC_ROWS`). Seznam je urejen od najnovejse igre naprej, stran
igre pa vrne glavo, serijo, draft, tabelo igralcev s predmeti, cilje, casovnico (V42), laning in buildi. Igra brez V42
podatkov ima `state: PARTIAL` in `null` v teh delih. Pogodba je v [public-analytics-api.md](public-analytics-api.md)
(razdelki 10-14), preverja jo `tools/replay/recompute_games.py`.

Od faze 5 ima casovnica igre se `timeline.winProbability`: Radiantovo ocenjeno verjetnost zmage za vsako minuto, od 0
do 100. Izracuna jo `WinProbabilityModel` ob branju strani iz shranjenih nizov zlata in XP ter ciljev, z logisticno
regresijo iz `analytics/win-probability/wp-2026-1.json` na classpathu (pise jo
`tools/replay/win_probability.py`), in jo vrne z verzijo modela. Brez nizov je `null`. Neznana znacilka v
datoteki ustavi zagon aplikacije. Pogodba je v razdelku 20 [public-analytics-api.md](public-analytics-api.md), metoda
in validacija v [analytics-win-probability.md](analytics-win-probability.md).

`GET /api/public/stats/heroes/{slug}`, `/players/{profileId}` in `/teams/{slug}` (faza 4) vrnejo stran heroja,
igralca ali ekipe iz istih stetih vrstic kot tabele (`PublicDetailRepository`), s filtri po turnirju, casu in patchu.
`row` je natanko vrstica tabele za to entiteto. Stran obstaja samo za entiteto z javno sledjo brez filtrov (heroj s
steto vrstico ali banom v javni igri, igralec ali ekipa s steto vrstico); vse drugo je `404 RESOURCE_NOT_FOUND`, zato
zasebni profil ali ekipa nista nikoli razkrita. Clanstvo v ekipi (`team_members`) ni javno: ekipa pokaze igralce, kot
so igrali, in oznaci postavo zadnje igre. Pogodba je v [public-analytics-api.md](public-analytics-api.md) (razdelki
15-19).

Rate limit: vse `/api/public/**` poti skupaj dovolijo privzeto 600 zahtev na minuto in IP naslov
(`DOTAOPS_PUBLIC_API_REQUESTS_PER_MINUTE`). Cez mejo je odgovor `429` s `code: RATE_LIMITED`, preden se izvede
poizvedba. Isti predikat uporabljajo tudi public scope primerjav, iskanje kandidatov in benchmarki.

## Admin refresh

`POST /api/admin/analytics/refresh`

Dostop: samo `ROLE_ADMIN`. Sinhrono pozene `private.refresh_dotaops_analytics()` (osvezi `mv_*` poglede) in vrne
`status` (`COMPLETED` ali `FAILED`), `reason`, `requestedAt`, `completedAt`, `durationMs` in `message`.
Napaka baze ne vrne `5xx`, ampak `status = FAILED`.

## Lookup endpointi

### Organizer tournaments

`GET /api/organizer/lookups/tournaments?limit=10`

Dostop: `ROLE_ORGANIZER` ali `ROLE_ADMIN`.

Vrne manageable turnirje trenutnega organizerja/admina:

- `tournamentId`
- `title`
- `status`

### My teams

`GET /api/me/lookups/teams?limit=10`

Dostop: `ROLE_PLAYER`.

Vrne trenutne aktivne ekipe igralca. Trenutni poslovni model praviloma pomeni 0 ali 1
aktivno ekipo.

### Team players

`GET /api/teams/{teamId}/lookups/players?limit=10`

Dostop: authenticated user. Service dovoli samo:

- aktivnega clana ekipe,
- organizerja, ce je ekipa povezana z njegovim manageable turnirjem,
- admina.

### Heroes

`GET /api/lookups/heroes?limit=10`

Dostop: public.

Vrne referencne hero podatke iz `public.heroes`.

## Skupni `summary` v primerjavah (Compare V2)

Oba compare endpointa vrneta `summary`, da UI ve, ali sta strani sploh primerljivi:

- `summary.status`:
  - `EMPTY`: nobena stran nima iger v scope-u,
  - `NOT_COMPARABLE`: ena stran nima iger v scope-u (ni skupnega scope-a),
  - `INSUFFICIENT_DATA`: vsaj ena stran ima manj kot `minimumGames` iger (5),
  - `COMPARABLE`: obe strani dosezeta minimum.
- `summary.message`: kratek opis stanja (angleski UI tekst).
- `summary.scope`: `kind` (`ADMIN`, `SHARED_TEAM`, `PUBLIC`; `MANAGED_TOURNAMENT` je bil organizerjev scope do
  6. 12. 2026),
  `accessScope`, `teamId`, `tournamentId`, `description`.
- `summary.sideA` / `summary.sideB`: `series` (`A`/`B`), `id`, `name`, `state`
  (`EMPTY`, `INSUFFICIENT_DATA`, `OK`), `eligibleGames`, `minimumGames`,
  `unknownOutcomeGames` (igre brez znanega zmagovalca, izlocene iz agregatov),
  `missingHeroRows`.

Razlike (`delta`) so vedno `A - B`. Ce ena stran vrednosti nima, je razlika `null`,
nikoli `0`.

## Team vs Team comparison

`GET /api/analytics/compare/teams`

Query parametri:

- `teamAId` required
- `teamBId` required
- `tournamentId` ali `tournament_id`
- `heroId` ali `hero_id`
- `from`
- `to`
- `limit` (dolzina hero seznamov na ekipo)

`profileId` in `teamId` nista dovoljena (`400`), ker bi pomenila drugacen filter za
vsako stran. Oba filtra (`tournamentId`, `heroId`, `from`, `to`) veljata enako za obe
ekipi.

Vir: samo igre, povezane z aplikacijo (`match_players -> match_games -> matches ->
tournaments`). Standalone igre niso vkljucene.

Dostop:

- admin: protected agregati,
- organizer: `403` (od 6. 12. 2026 organizer nima analitike),
- player: public-safe primerjava (javni turnirji, isti predikat kot javna analitika), ce je clan ene od
  primerjanih ekip,
  sicer `403`.

Response vsebuje:

- `summary` (glej zgoraj)
- `teamA`, `teamB`, `teams`
- `delta`: `gamesPlayed`, `wins`, `losses`, `winRate`, `avgKda`, `avgKills`,
  `avgDeaths`, `avgAssists`, `avgGpm`, `avgXpm`, `avgHeroDamage` (A - B)
- `teamAHeroes`, `teamBHeroes`: hero metrike vsake ekipe posebej. Vsak agregat je
  grupiran po `teamId`; `teamGames` je imenovalec te ekipe, `pickRate =
  gamesPlayed / teamGames * 100`. Ekipi se nikoli ne sestejeta.
- `heroComparisons`: heroji, ki sta jih igrali obe ekipi: `teamA`, `teamB`, `delta`
  (`gamesPlayed`, `winRate`, `pickRate`, `kda`, `avgDeaths`, `avgGpm`, `avgXpm`,
  `avgHeroDamage`), `sufficientSample` (vsaj `minimumGames` = 3 iger na vsaki strani).
- `recentMatches`: medsebojne tekme
- `filters.accessScope`

Odstranjeno v V2: `heroMetrics` (prej prazen ali zdruzen A+B seznam).

## Player vs Player comparison

`GET /api/analytics/compare/players`

Query parametri:

- `profileAId` required
- `profileBId` required
- `tournamentId` ali `tournament_id`
- `teamId` ali `team_id`
- `heroId` ali `hero_id`
- `from`
- `to`
- `limit`

Dostop:

- admin: protected agregati,
- organizer: `403` (od 6. 12. 2026 organizer nima analitike),
- player: protected agregati samo, ce sta primerjana igralca v isti aktivni ekipi kot
  trenutni igralec, in samo iz iger, odigranih za to skupno ekipo (backend vsili
  `teamId` skupne ekipe; tuja ekipa v `teamId` ne odpre protected scope-a). Ce si
  igralci delijo vec ekip, je `teamId` obvezen (`400`). Sicer lahko igralec primerja
  katerakoli dva igralca (tudi dva tuja) v public scope-u: samo public turnirske igre,
  enake stevilke kot na javnih analytics straneh (od 6. 12. 2026).

KDA se racuna iz normaliziranih `match_players` vrstic:

```sql
(sum(kills) + sum(assists)) / greatest(sum(deaths), 1)
```

Vir: samo dovoljeni skupni aplikacijski scope (igre, povezane z aplikacijo). Standalone
igre ali sirsa zasebna zgodovina drugega profila se nikoli ne uporabijo.

Response vsebuje:

- `summary` (glej zgoraj; `EMPTY` / `NOT_COMPARABLE`, ce ni skupnega scope-a)
- `playerA`
- `playerB`
- `players`
- `headlineComparison`
- `profileAHeroDetails`, `profileBHeroDetails`: hero pool vsakega igralca posebej
- `sharedHeroComparisons`: heroji, ki sta jih igrala oba (iz celotnih poolov)
- `enrichedMatchHistory`
- `recentMatches`
- `warnings` (npr. `LOW_PLAYER_SAMPLE`)
- `filters.accessScope`

Odstranjeno v V2: `profileAHeroPerformance`, `profileBHeroPerformance`, `sharedHeroes`.

`recentMatches` vrne samo tekme/igre, kjer sta oba primerjana igralca prisotna v
normaliziranih match player podatkih.

## Kandidati za primerjavo igralcev

`GET /api/analytics/compare/players/candidates`

Query parametri: `query` (ali `q`, `search`, najvec 80 znakov; sprejme tudi OpenDota player URL),
`tournamentId`, `teamId`, `heroId`, `from`, `to` (s camelCase/snake_case aliasi) in `limit` (privzeto `10`,
najvec `20`).

Dostop sledi pravilom primerjave:

- admin: vsi analizirani igralci,
- organizer: `403` (od 6. 12. 2026),
- player z `teamId` svoje aktivne ekipe: soigralci iz te ekipe,
- player brez tega: analizirani igralci v public-safe scope-u (brez filtra `teamId`),
- ostali: `403`.

Delni `query` najde igralca po imenu, nicku ali imenu ekipe (npr. `falcons` vrne igralce Team Falcons);
account ID se ujame le v celoti.

Response: `query`, `exactMatch`, `ambiguous`, `candidates`.

## Error primeri

- `401 UNAUTHORIZED`: manjkajoc ali neveljaven JWT/Steam session za protected route.
- `403 FORBIDDEN`: uporabnik nima role ali scope pravic.
- `400 VALIDATION_FAILED`: neveljaven ali manjkajoc parameter; `errors[0].field` ga poimenuje.
- `400 BAD_REQUEST`: `from >= to`, enaka primerjana igralca/ekipi, neskladen path/query
  `tournamentId` ali `profileId`/`teamId` pri team primerjavi.
- `404 NOT_FOUND`: primerjana ekipa ali profil ne obstaja.

## Migracija in indeksi

`V33__analytics_filter_lookup_indexes.sql` doda indekse za casovne analytics filtre,
import filtre in active roster lookup:

- `matches(scheduled_at|started_at|finished_at)`
- `match_games(started_at|finished_at)`
- `match_imports(requested_at|completed_at)`
- `team_members(profile_id, team_id) where is_active`

## Znane omejitve

- Match history v role-based `/api/me/...` endpointih ostaja empty-state, dokler ni
  locen produktni dogovor za prikaz osebne zgodovine tekem.
- Organizer od 6. 12. 2026 nima analitike (`403` na team, benchmark, compare in organizer analytics endpointih;
  Spring pravilo in servis). Ostanejo mu samo lookupi (`/api/organizer/lookups/tournaments`,
  `/api/teams/{teamId}/lookups/players`), ki vrnejo imena, ne statistike.
- Podatki so odvisni od normaliziranih `match_players`, `match_games`, `matches` in
  `match_imports` vrstic. Ce import ni zakljucen ali igralci niso povezani s profili,
  agregati ostanejo prazni/default.
- `/api/me/analytics/heroes` in hero mastery (V1) berejo samo turnirske igre (inner join na `matches` in
  `tournaments`), zato standalone importi tam manjkajo, in manjkajoce K/D/A spremenijo v `0`
  (`coalesce(mp.kills, 0)`). Snapshot, forma (#163, #164) in Hero Analytics V2 (`/heroes/v2`, ki ga od 8. 12. 2026
  uporablja zavihek Heroes) tega problema nimajo.
- Napredne metrike (#170: pozicije, laning, vision, objektivi, draft) so v bazi, vendar jih noben analytics
  endpoint se ne vraca. Snapshot uporabi samo `match_games.opendota_parse_version` za stetje parsanih iger.

## Testi

Relevantni testi:

- `AnalyticsFiltersTest`
- `AnalyticsRepositoryTest`
- `RoleBasedAnalyticsServiceTest`
- `AnalyticsLookupServiceTest`
- `AnalyticsComparisonServiceTest`
- `AnalyticsComparisonControllerTest`
- `ComparisonSummaryResponseTest`
- `AnalyticsComparisonIntegrationTest` (lokalna baza)
- `PublicAnalyticsControllerTest`
- `PublicApiRateLimitTest`, `RequestRateLimiterTest` (rate limit javnega API-ja)
- `PublicTournamentVisibilityTest`
- `AnalyticsEdgeCaseIntegrationTest` (lokalna baza; draft, archived in zasebni turnirji ter standalone igre niso
  v nobenem javnem odgovoru)
- `SecurityConfigTest`

Zagon:

```bash
cd backend
./mvnw test
```

Na Windows:

```powershell
cd backend
.\mvnw.cmd test
```
