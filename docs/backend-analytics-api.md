# Backend Analytics API

> Ta dokument je inventar trenutne backend implementacije in DTO-jev, ne normativni semantic source of truth. Canonical analytics source, scope, lifecycle in data-quality pogodba je v [analytics-source-and-scope.md](analytics-source-and-scope.md); ob konfliktu velja canonical pogodba.

Ta dokument opisuje backend pogodbo za FE-15 analytics. Vsi endpointi vracajo samo
realne podatke iz baze. Ce podatkov ni, backend vrne `null`, `0` ali prazne sezname.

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

`GET /api/me/analytics/insights` vraca determinicne interpretacije za trenutnega
igralca. Trend insighti lahko uporabijo context-aware utezi za zelo slabe ali stomp
igre, vendar samo pri interpretaciji dolgorocnih povprecij. Surovi progress in match
history podatki se ne spremenijo.

`GET /api/me/analytics/snapshot` (#163) in `GET /api/me/analytics/form` (#164) vracata
osebni posnetek (pokritost, povzetek, heroji, zadnje igre) in zadnjo formo (okna 5/10/20,
Radiant/Dire in aplikacija/samostojne igre). Za razliko od ostalih analitik stejeta tudi
samostojne igre (`match_games.match_id` je prazen), ker igralec bere samo svoje vrstice.
Dostop: samo `ROLE_PLAYER`; skupni filtri razen `limit`; drug `profileId` vrne `403`.
Polna pogodba, stanja (`EMPTY`, `INSUFFICIENT_DATA`, `PARTIAL`, `OK`) in pravila stetja so v
[personal-analytics-snapshot-api.md](personal-analytics-snapshot-api.md).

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

Dostop: `ROLE_PLAYER` samo za aktivnega clana ali kapetana te ekipe; `ROLE_ORGANIZER` in `ROLE_ADMIN`
samo z obveznim `tournamentId` turnirja, ki ga upravljata (brez njega `400`, tuj turnir `403`).
Filtri: `from`, `to`, `tournamentId`, `heroId`. Polna pogodba je v
[team-analytics-api.md](team-analytics-api.md).

### Organizer overview

`GET /api/organizer/analytics`

Dostop: `ROLE_ORGANIZER` ali `ROLE_ADMIN`.

Vrne realne count agregate za organizerjeve manageable turnirje. `tournamentId`, `teamId`,
`from` in `to` se uporabijo tam, kjer imajo realen vir. `profileId` in `heroId` se
uporabita pri match/import agregatih, kjer obstajajo `match_players` podatki.

### Organizer tournament analytics

`GET /api/organizer/tournaments/{tournamentId}/analytics`

Dostop: organizer/admin, ki lahko upravlja podani turnir.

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
- `summary.scope`: `kind` (`ADMIN`, `MANAGED_TOURNAMENT`, `SHARED_TEAM`, `PUBLIC`),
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
- organizer: zahteva `tournamentId` in `canManage(tournamentId)`,
- player: public-safe primerjava (`t.is_public`), ce je clan ene od primerjanih ekip,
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
- organizer: zahteva `tournamentId` in `canManage(tournamentId)`,
- player: protected agregati samo, ce sta primerjana igralca v isti aktivni ekipi kot
  trenutni igralec, in samo iz iger, odigranih za to skupno ekipo (backend vsili
  `teamId` skupne ekipe; tuja ekipa v `teamId` ne odpre protected scope-a). Ce si
  igralci delijo vec ekip, je `teamId` obvezen (`400`). Sicer lahko igralec primerja
  sebe z drugim igralcem samo v public-safe scope-u.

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

## Error primeri

- `401 UNAUTHORIZED`: manjkajoc ali neveljaven JWT/Steam session za protected route.
- `403 FORBIDDEN`: uporabnik nima role ali scope pravic.
- `400 BAD_REQUEST`: `from > to`, enaka primerjana igralca/ekipi, manjkajoc
  organizer `tournamentId` pri primerjavi, neskladen path/query `tournamentId` ali
  `profileId`/`teamId` pri team primerjavi.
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
- Organizer comparison brez `tournamentId` je zavrnjen, da ne bi endpoint po nesreci
  agregiral podatkov iz turnirjev, ki niso v organizerjevem scope-u.
- Podatki so odvisni od normaliziranih `match_players`, `match_games`, `matches` in
  `match_imports` vrstic. Ce import ni zakljucen ali igralci niso povezani s profili,
  agregati ostanejo prazni/default.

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
